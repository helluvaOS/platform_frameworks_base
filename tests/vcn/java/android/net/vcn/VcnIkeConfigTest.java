/*
 * Copyright (C) 2020 The Android Open Source Project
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

package android.net.vcn;

import static android.net.ipsec.ike.SaProposal.DH_GROUP_2048_BIT_MODP;
import static android.net.ipsec.ike.SaProposal.ENCRYPTION_ALGORITHM_AES_GCM_12;
import static android.net.ipsec.ike.SaProposal.PSEUDORANDOM_FUNCTION_AES128_XCBC;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.ipsec.ike.IkeFqdnIdentification;
import android.net.ipsec.ike.IkeSaProposal;
import android.net.ipsec.ike.IkeSessionParams;
import android.net.ipsec.ike.SaProposal;
import android.net.ipsec.ike.VcnIkeConfig;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class VcnIkeConfigTest {
    private Context mMockContext;
    private ConnectivityManager mMockConnectManager;
    private Network mMockDefaultNetwork;

    public VcnIkeConfigTest() {
        mMockContext = mock(Context.class);

        mMockConnectManager = mock(ConnectivityManager.class);
        doReturn(mMockConnectManager)
                .when(mMockContext)
                .getSystemService(Context.CONNECTIVITY_SERVICE);

        mMockDefaultNetwork = mock(Network.class);
        doReturn(mMockDefaultNetwork).when(mMockConnectManager).getActiveNetwork();
    }

    private IkeSessionParams buildIkeSessionParams() {
        IkeSaProposal saProposal =
                new IkeSaProposal.Builder()
                        .addEncryptionAlgorithm(
                                ENCRYPTION_ALGORITHM_AES_GCM_12, SaProposal.KEY_LEN_AES_128)
                        .addDhGroup(DH_GROUP_2048_BIT_MODP)
                        .addPseudorandomFunction(PSEUDORANDOM_FUNCTION_AES128_XCBC)
                        .build();

        return new IkeSessionParams.Builder(mMockContext)
                .setServerHostname("10.10.10.1")
                .addSaProposal(saProposal)
                .setLocalIdentification(new IkeFqdnIdentification("test.com"))
                .setRemoteIdentification(new IkeFqdnIdentification("client.com"))
                .setAuthPsk("IKE_PSK".getBytes())
                .build();
    }

    @Test
    public void testConstructVcnIkeConfigWithIkeParams() {
        VcnIkeConfig config = new VcnIkeConfig(buildIkeSessionParams());

        TesVcnGatewayConnectionConfig testConfig =
                TesVcnGatewayConnectionConfig.buildFromPersistableBundle(
                        mMockContext, config.toPersistableBundle());

        TesVcnGatewayConnectionConfig testConfig2 =
                TesVcnGatewayConnectionConfig.buildFromPersistableBundle(
                        mMockContext, testConfig.toPersistableBundle());
    }
}
