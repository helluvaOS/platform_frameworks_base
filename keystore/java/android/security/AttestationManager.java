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

package android.security;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemService;
import android.content.Context;
import android.os.RemoteException;
import android.util.Log;

import java.io.ByteArrayInputStream;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

/**
 * Provides methods for securely attesting the properties of the device.
 *
 * <p>Use {@link Context#getSystemService(String))} with {@link Context#ATTESTATION_SERVICE} to
 * create an {@link AttestationManager}.
 */
@SystemService(Context.ATTESTATION_SERVICE)
public final class AttestationManager {
    private static final String TAG = "AttestationManager";

    /** Specifies that the device should attest to the its {@link Build.BRAND}. */
    public static final int DEVICE_IDENTIFIER_BRAND = 0;

    /** Specifies that the device should attest to the its {@link Build.DEVICE}. */
    public static final int DEVICE_IDENTIFIER_DEVICE = 1;

    /** Specifies that the device should attest to the its {@link Build.PRODUCT}. */
    public static final int DEVICE_IDENTIFIER_PRODUCT = 2;

    /** Specifies that the device should attest to the its {@link Build.MANUFACTURER}. */
    public static final int DEVICE_IDENTIFIER_MANUFACTURER = 3;

    /** Specifies that the device should attest to the its {@link Build.MODEL}. */
    public static final int DEVICE_IDENTIFIER_MODEL = 4;

    /**
     * Specifies that the device should attest to the IMEIs for all radios, as provided by {@link
     * TelephonyManager}.
     */
    public static final int DEVICE_IDENTIFIER_IMEI = 5;

    /**
     * Specifies that the device should attest to the MEIDs for all radios, as provided by {@link
     * TelephonyManager}.
     */
    public static final int DEVICE_IDENTIFIER_MEID = 6;

    /** Specifies that the device should attest to the its {@link Build#getSerial()}. */
    public static final int DEVICE_IDENTIFIER_SERIAL = 7;

    /** @hide */
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"DEVICE_IDENTIFIER"},
            value = {
                DEVICE_IDENTIFIER_BRAND,
                DEVICE_IDENTIFIER_DEVICE,
                DEVICE_IDENTIFIER_PRODUCT,
                DEVICE_IDENTIFIER_MANUFACTURER,
                DEVICE_IDENTIFIER_MODEL,
                DEVICE_IDENTIFIER_IMEI,
                DEVICE_IDENTIFIER_MEID,
                DEVICE_IDENTIFIER_SERIAL,
            })
    public @interface DeviceIdentifier {}

    final IAttestationManager mService;

    /** {@hide} */
    public AttestationManager(IAttestationManager service) {
        mService = service;
    }

    /**
     * Attest to a list of device identifiers.
     *
     * <p>This command will only succeed if the caller holds the correct permissions for the
     * requested identifiers.
     *
     * <p>Usage example:
     *
     * <pre class="prettyprint">
     * DeviceAttestationRequest dar =
     *      new DeviceAttestationRequest.Builder(attestationChallenge)
     *          .addIdentifier(AttestationManager.DEVICE_IDENTIFIER_BRAND)
     *          .addIdentifier(AttestationManager.DEVICE_IDENTIFIER_DEVICE)
     *          .setIndividualAttestation(true) // default = false
     *          .build();
     * List<X509Certificate> certChain = attestationManager.attestDevice(dar);
     * </pre>
     *
     * @param dar request containing the attestation challenge and the identifiers to be attested.
     * @return the full certificate chain, with the attestation included as an extension in the last
     *     certificate.
     * @throws SecurityException if the caller does not hold the correct permissions for the
     *     requested identifiers
     */
    public @NonNull List<X509Certificate> attestDevice(@NonNull DeviceAttestationRequest dar) {
        ByteArray[] certificates;
        try {
            certificates =
                    mService.attestDevice(
                            dar.getIdentifiers(),
                            dar.isIndividualAttestation(),
                            dar.getAttestationChallenge());
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }

        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        List<X509Certificate> result = new ArrayList<X509Certificate>();
        for (ByteArray certificateBytes : certificates) {
            try {
                result.add(
                        (X509Certificate)
                                cf.generateCertificate(
                                        new ByteArrayInputStream(certificateBytes.data)));
            } catch (CertificateException e) {
                Log.e(TAG, "Could not parse one of the returned certificates in the chain", e);
            }
        }
        return result;
    }
}
