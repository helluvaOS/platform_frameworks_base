/*
 * Copyright (C) 2018 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.net.ip;

import static android.net.dhcp.DhcpPacket.ENCAP_L2;

import static junit.framework.Assert.fail;

import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.AlarmManager;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.net.ConnectivityManager;
import android.net.IIpMemoryStore;
import android.net.INetd;
import android.net.TestNetworkInterface;
import android.net.TestNetworkManager;
import android.net.dhcp.DhcpPacket;
import android.net.shared.ProvisioningConfiguration;
import android.net.util.InterfaceParams;
import android.net.util.PacketReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;

import androidx.annotation.Nullable;
import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.internal.R;
import com.android.server.NetworkObserverRegistry;
import com.android.server.NetworkStackService;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.FileDescriptor;
import java.util.Arrays;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Tests for IpClient.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class IpClientIntegrationTest {
    private static final int DEFAULT_AVOIDBADWIFI_CONFIG_VALUE = 1;
    private static final String TAG = "IpClientIntegrationTest";

    private static final int PACKET_TIMEOUT_MS = 5_000;

    @Mock private Context mContext;
    @Mock private ConnectivityManager mCm;
    @Mock private INetd mNetd;
    @Mock private Resources mResources;
    @Mock private IIpClientCallbacks mCb;
    @Mock private AlarmManager mAlarm;
    @Mock private IpClient.Dependencies mDependencies;
    @Mock private ContentResolver mContentResolver;
    @Mock private NetworkStackService.NetworkStackServiceManager mNetworkStackServiceManager;
    @Mock private IIpMemoryStore mIpMemoryStore;
    @Mock private InterfaceParams mInterfaceParams;

    private String mIfaceName;
    private HandlerThread mPacketReaderThread;
    private TapPacketReader mPacketReader;
    private IpClient mIpc;

    private static final int DATA_BUFFER_LEN = 4096;

    private static class TapPacketReader extends PacketReader {
        private final ParcelFileDescriptor mTapFd;
        private final Queue<byte[]> mReceivedPackets = new ConcurrentLinkedDeque<>();
        // Semaphore incremented for each packet received, decremented before consuming them.
        private final Semaphore mWaitForPacketLock = new Semaphore(0);

        TapPacketReader(Handler h, ParcelFileDescriptor tapFd) {
            super(h, DATA_BUFFER_LEN);
            mTapFd = tapFd;
        }

        @Override
        protected FileDescriptor createFd() {
            return mTapFd.getFileDescriptor();
        }

        @Override
        protected void handlePacket(byte[] recvbuf, int length) {
            final byte[] newPacket = Arrays.copyOf(recvbuf, length);
            mReceivedPackets.add(newPacket);
            mWaitForPacketLock.release();
        }

        /**
         * Get the next packet that was received on the interface.
         *
         * <p>Blocks for at most {@code timeoutMs} if no packet is available.
         */
        @Nullable
        public byte[] popPacket(int timeoutMs) {
            try {
                if (mWaitForPacketLock.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS)) {
                    return mReceivedPackets.remove();
                }
            } catch (InterruptedException e) {
                // Fall through
            }
            return null;
        }
    }

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        when(mContext.getSystemService(eq(Context.ALARM_SERVICE))).thenReturn(mAlarm);
        when(mContext.getSystemService(eq(ConnectivityManager.class))).thenReturn(mCm);
        when(mContext.getResources()).thenReturn(mResources);
        when(mDependencies.getNetd(any())).thenReturn(mNetd);
        when(mResources.getInteger(R.integer.config_networkAvoidBadWifi))
                .thenReturn(DEFAULT_AVOIDBADWIFI_CONFIG_VALUE);
        when(mContext.getContentResolver()).thenReturn(mContentResolver);
        when(mDependencies.getInterfaceParams(any())).thenReturn(mInterfaceParams);
        when(mNetworkStackServiceManager.getIpMemoryStoreService()).thenReturn(mIpMemoryStore);

        setUpTapInterface();
        setUpIpClient();
    }

    private void setUpTapInterface() {
        final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        // Adopt the shell permission identity to create a test TAP interface.
        inst.getUiAutomation().adoptShellPermissionIdentity();

        final TestNetworkInterface iface;
        try {
            final TestNetworkManager tnm = (TestNetworkManager)
                    inst.getContext().getSystemService(Context.TEST_NETWORK_SERVICE);
            iface = tnm.createTapInterface();
        } finally {
            // Drop the identity in order to regain the network stack permissions, which the shell
            // does not have.
            inst.getUiAutomation().dropShellPermissionIdentity();
        }
        mIfaceName = iface.getInterfaceName();

        mPacketReaderThread = new HandlerThread(IpClientIntegrationTest.class.getSimpleName());
        mPacketReaderThread.start();

        final ParcelFileDescriptor tapFd = iface.getFileDescriptor();
        mPacketReader = new TapPacketReader(mPacketReaderThread.getThreadHandler(), tapFd);
        mPacketReader.start();
    }

    private void setUpIpClient() throws Exception {
        final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        IBinder netdIBinder = (IBinder) inst.getContext().getSystemService(Context.NETD_SERVICE);
        INetd netd = INetd.Stub.asInterface(netdIBinder);
        when(mContext.getSystemService(eq(Context.NETD_SERVICE))).thenReturn(netdIBinder);
        assertNotNull(netd);

        NetworkObserverRegistry reg = new NetworkObserverRegistry();
        reg.register(netd);
        mIpc = new IpClient(mContext, mIfaceName, mCb, reg, mNetworkStackServiceManager);
    }

    @After
    public void tearDown() throws Exception {
        if (mPacketReader != null) {
            mPacketReader.stop(); // Also closes the socket
        }
        if (mPacketReaderThread != null) {
            mPacketReaderThread.quitSafely();
        }
    }

    @Test
    public void testDhcpInit() throws Exception {
        ProvisioningConfiguration config = new ProvisioningConfiguration.Builder()
                .withoutIpReachabilityMonitor()
                .build();

        mIpc.startProvisioning(config);
        verify(mCb, times(1)).setNeighborDiscoveryOffload(true);

        byte[] packet;
        while ((packet = mPacketReader.popPacket(PACKET_TIMEOUT_MS)) != null) {
            try {
                final DhcpPacket dhcpPacket = DhcpPacket.decodeFullPacket(
                        packet, packet.length, ENCAP_L2);
                // TODO: make DhcpDiscoverPacket public and verify packet contents
                return;
            } catch (DhcpPacket.ParseException e) {
                // Fall through
            }
        }

        fail("No DHCPDISCOVER received on interface");
    }
}
