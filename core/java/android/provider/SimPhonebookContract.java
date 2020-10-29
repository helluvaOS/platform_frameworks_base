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

package android.provider;

import static android.provider.SimPhonebookContract.ElementaryFiles.EF_ADN;
import static android.provider.SimPhonebookContract.ElementaryFiles.EF_ADN_PATH_SEGMENT;
import static android.provider.SimPhonebookContract.ElementaryFiles.EF_FDN;
import static android.provider.SimPhonebookContract.ElementaryFiles.EF_FDN_PATH_SEGMENT;
import static android.provider.SimPhonebookContract.ElementaryFiles.EF_SDN;
import static android.provider.SimPhonebookContract.ElementaryFiles.EF_SDN_PATH_SEGMENT;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.telephony.SubscriptionInfo;
import android.telephony.TelephonyManager;
import android.util.AndroidRuntimeException;

import com.android.internal.util.Preconditions;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * The contract between the provider of contact records on the device's SIM cards and applications.
 * Contains definitions of the supported URIs and columns.
 *
 * <p>This content provider does not support any of the QUERY_ARG_SQL* bundle arguments. An
 * IllegalArgumentException will be thrown if these are included.
 */
public final class SimPhonebookContract {

    /** The authority for the icc provider. */
    public static final String AUTHORITY = "com.android.simphonebook";
    /** The content:// style uri to the authority for the SIM phonebook provider. */
    @NonNull
    public static final Uri AUTHORITY_URI = Uri.parse("content://com.android.simphonebook");

    private SimPhonebookContract() {
    }

    /**
     * The Uri path element used to indicate that the following path segment is a subscription ID
     * for the SIM card that will be operated on.
     *
     * @hide
     */
    @SystemApi
    public static final String SUBSCRIPTION_ID_PATH_SEGMENT = "subid";

    /**
     * Returns the Uri path segment used to reference the specified elementary file type for Uris
     * returned by this API.
     *
     * @hide
     */
    @NonNull
    @SystemApi
    public static String getEfUriPath(@ElementaryFiles.EfType int efType) {
        switch (efType) {
            case EF_ADN:
                return EF_ADN_PATH_SEGMENT;
            case EF_FDN:
                return EF_FDN_PATH_SEGMENT;
            case EF_SDN:
                return EF_SDN_PATH_SEGMENT;
            default:
                throw new IllegalArgumentException("Unsupported EfType " + efType);
        }
    }

    /** Constants for the contact records on a SIM card. */
    public static final class SimRecords {

        /**
         * The subscription ID of the SIM the record is from.
         *
         * @see SubscriptionInfo#getSubscriptionId()
         */
        public static final String SUBSCRIPTION_ID = "subscription_id";
        /**
         * The type of the elementary file the record is from.
         *
         * @see ElementaryFiles#EF_ADN
         * @see ElementaryFiles#EF_FDN
         * @see ElementaryFiles#EF_SDN
         */
        public static final String ELEMENTARY_FILE_TYPE = "elementary_file_type";
        /**
         * The 1-based offset of the record in the elementary file that contains it.
         *
         * <p>This can be used to access individual SIM records by appending it to the
         * elementary file URIs but it is not like a normal database ID because it is not
         * auto-incrementing and it is not unique across SIM cards or elementary files. Hence, care
         * should taken when using it to ensure that is applied to the correct SIM and EF.
         *
         * @see #getItemUri(int, int, int)
         */
        public static final String RECORD_NUMBER = "record_number";
        /**
         * The name for this record.
         *
         * <p>An {@link SimPhonebookException} will be thrown by insert and update if this exceeds
         * the maximum supported length or contains unsupported characters.
         *
         * @see ElementaryFiles#NAME_MAX_LENGTH
         */
        public static final String NAME = "name";
        /**
         * The phone number for this record.
         *
         * <p>A {@link SimPhonebookException} will be thrown by insert and update if this is null,
         * it is empty, it exceeds the maximum supported length or contains unsupported characters.
         *
         * @see ElementaryFiles#PHONE_NUMBER_MAX_LENGTH
         */
        public static final String PHONE_NUMBER = "number";

        /** The MIME type of a CONTENT_URI subdirectory of a single SIM record. */
        public static final String CONTENT_ITEM_TYPE = "vnd.android.cursor.item/sim-contact_v2";
        /** The MIME type of CONTENT_URI providing a directory of SIM records. */
        public static final String CONTENT_TYPE = "vnd.android.cursor.dir/sim-contact_v2";

        /**
         * Key for the PIN2 needed to modify FDN record that should be passed in the Bundle
         * passed to {@link ContentResolver#insert(Uri, ContentValues, Bundle)},
         * {@link ContentResolver#update(Uri, ContentValues, Bundle)}
         * and {@link ContentResolver#delete(Uri, Bundle)}.
         *
         * <p>Modifying FDN records also requires either
         * {@link android.Manifest.permission#MODIFY_PHONE_STATE} or
         * {@link TelephonyManager#hasCarrierPrivileges()}
         *
         * @hide
         */
        @SystemApi
        public static final String QUERY_ARG_PIN2 = "android:query-arg-pin2";

        private SimRecords() {
        }

        /**
         * Returns the content Uri for the specified elementary file on the specified SIM.
         *
         * <p>When queried this Uri will return all of the contact records in the specified
         * elementary file on the specified SIM. The available subscriptionIds and efTypes can
         * be discovered by querying {@link ElementaryFiles#CONTENT_URI}.
         *
         * @param subscriptionId the subscriptionId of the SIM card that this Uri will reference
         * @param efType         the elementary file on the SIM that this Uri will reference
         * @see ElementaryFiles#EF_ADN
         * @see ElementaryFiles#EF_FDN
         * @see ElementaryFiles#EF_SDN
         */
        @NonNull
        public static Uri getContentUri(int subscriptionId, @ElementaryFiles.EfType int efType) {
            return buildContentUri(subscriptionId, efType).build();
        }

        /**
         * Content Uri for the specific SIM record with the provided {@link #RECORD_NUMBER}.
         *
         * <p>When queried this will return the record in the specified elementary file and SIM card
         * that has the specified record number.
         */
        @NonNull
        public static Uri getItemUri(
                int subscriptionId, @ElementaryFiles.EfType int efType, int recordNumber) {
            // Elementary file record indices are 1-based.
            Preconditions.checkArgument(recordNumber > 0, "Invalid recordNumber");

            return buildContentUri(subscriptionId, efType)
                    .appendPath(String.valueOf(recordNumber))
                    .build();
        }

        private static Uri.Builder buildContentUri(
                int subscriptionId, @ElementaryFiles.EfType int efType) {
            return new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT)
                    .authority(AUTHORITY)
                    .appendPath(SUBSCRIPTION_ID_PATH_SEGMENT)
                    .appendPath(String.valueOf(subscriptionId))
                    .appendPath(getEfUriPath(efType));
        }
    }

    /** Constants for metadata about the elementary files of the SIM cards in the phone. */
    public static final class ElementaryFiles {

        /** {@link SubscriptionInfo#getSimSlotIndex()} of the SIM for this row. */
        public static final String SLOT_INDEX = "slot_index";
        /** {@link SubscriptionInfo#getSubscriptionId()} of the SIM for this row. */
        public static final String SUBSCRIPTION_ID = "subscription_id";
        /**
         * The elementary file type for this row.
         *
         * @see ElementaryFiles#EF_ADN
         * @see ElementaryFiles#EF_FDN
         * @see ElementaryFiles#EF_SDN
         */
        public static final String EF_TYPE = "ef_type";
        /** The maximum number of records supported by the elementary file. */
        public static final String MAX_RECORDS = "max_records";
        /** Count of the number of records that are currently stored in the elementary file. */
        public static final String RECORD_COUNT = "record_count";
        /** The maximum length supported for the name of a record in the elementary file. */
        public static final String NAME_MAX_LENGTH = "name_max_length";
        /**
         * The maximum length supported for the phone number of a record in the elementary file.
         */
        public static final String PHONE_NUMBER_MAX_LENGTH = "phone_number_max_length";

        /**
         * A value for an elementary file that is not recognized.
         *
         * <p>Generally this should be ignored. If new values are added then this will be used
         * for apps that target SDKs where they aren't defined.
         */
        public static final int EF_UNKNOWN = 0;
        /**
         * Type for accessing records in the "abbreviated dialing number" (ADN) elementary file on
         * the SIM.
         *
         * <p>ADN records are typically user created.
         */
        public static final int EF_ADN = 1;
        /**
         * Type for accessing records in the "fixed dialing number" (FDN) elementary file on the
         * SIM.
         *
         * <p>FDN numbers are the numbers that are allowed to dialed for outbound calls when FDN is
         * enabled.
         *
         * <p>FDN records cannot be modified by applications. Hence, insert, update and
         * delete methods operating on this Uri will throw UnsupportedOperationException
         */
        public static final int EF_FDN = 2;
        /**
         * Type for accessing records in the "service dialing number" (SDN) elementary file on the
         * SIM.
         *
         * <p>Typically SDNs are preset numbers provided by the carrier for common operations (e.g.
         * voicemail, check balance, etc).
         *
         * <p>SDN records cannot be modified by applications. Hence, insert, update and delete
         * methods
         * operating on this Uri will throw UnsupportedOperationException
         */
        public static final int EF_SDN = 3;
        /** @hide */
        @SystemApi
        public static final String EF_ADN_PATH_SEGMENT = "adn";
        /** @hide */
        @SystemApi
        public static final String EF_FDN_PATH_SEGMENT = "fdn";
        /** @hide */
        @SystemApi
        public static final String EF_SDN_PATH_SEGMENT = "sdn";
        /** The MIME type of CONTENT_URI providing a directory of ADN-like elementary files. */
        public static final String CONTENT_TYPE = "vnd.android.cursor.dir/sim-elementary-file";
        /** The MIME type of a CONTENT_URI subdirectory of a single ADN-like elementary file. */
        public static final String CONTENT_ITEM_TYPE =
                "vnd.android.cursor.item/sim-elementary-file";
        /**
         * The Uri path segment used to construct Uris for the metadata defined in this class.
         *
         * @hide
         */
        @SystemApi
        public static final String ELEMENTARY_FILES_PATH_SEGMENT = "elementary_files";

        /** Content URI for the ADN-like elementary files available on the device. */
        @NonNull
        public static final Uri CONTENT_URI = AUTHORITY_URI
                .buildUpon()
                .appendPath(ELEMENTARY_FILES_PATH_SEGMENT).build();

        private ElementaryFiles() {
        }

        /**
         * Returns a content uri for a specific elementary file.
         *
         * <p>If a SIM with the specified subscriptionId is not present an exception will be thrown.
         * If the SIM doesn't support the specified elementary file it will have a zero value for
         * {@link #MAX_RECORDS}.
         */
        @NonNull
        public static Uri getItemUri(int subscriptionId, @EfType int efType) {
            return CONTENT_URI.buildUpon().appendPath(SUBSCRIPTION_ID_PATH_SEGMENT)
                    .appendPath(String.valueOf(subscriptionId))
                    .appendPath(getEfUriPath(efType))
                    .build();
        }

        /**
         * Annotation for the valid elementary file types.
         *
         * @hide
         */
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(
                prefix = {"EF"},
                value = {EF_UNKNOWN, EF_ADN, EF_FDN, EF_SDN})
        public @interface EfType {
        }
    }

    /**
     * Exception thrown by the SIM phonebook provider when errors occur.
     */
    public static final class SimPhonebookException extends AndroidRuntimeException implements
            Parcelable {
        /**
         * An error occurred during an operation that did not match any other specific
         * {@link ErrorCode}.
         */
        public static final int ERROR_UNSPECIFIED = 0;
        /**
         * The SIM card that this phonebook is on is not present (e.g. because the user removed it
         * or it is unavailable).
         */
        public static final int ERROR_MISSING_SIM = 1;
        /**
         * The elementary file type that was specified for an operation isn't supported by the
         * SIM card
         * that was specified.
         */
        public static final int ERROR_UNSUPPORTED_EF = 2;
        /**
         * An insert operation could not be performed because the specified EF on the specified SIM
         * already has the maximum number of records it can support.
         */
        public static final int ERROR_EF_FULL = 3;
        /**
         * An insert or update operation could not be performed because the values provided were
         * too long or contained unsupported characters.
         *
         * @see #getSanitizedValues()
         */
        public static final int ERROR_INVALID_DATA = 4;
        /**
         * An insert, update or delete operation timed out waiting for another write operation
         * to complete.
         */
        public static final int ERROR_TIMEOUT = 5;

        @NonNull
        public static final Creator<SimPhonebookException> CREATOR =
                new Creator<SimPhonebookException>() {

                    @Override
                    public SimPhonebookException createFromParcel(@NonNull Parcel in) {
                        return new SimPhonebookException(in);
                    }

                    @NonNull
                    @Override
                    public SimPhonebookException[] newArray(int size) {
                        return new SimPhonebookException[size];
                    }
                };

        private final int mErrorCode;
        private final ContentValues mSanitizedValues;

        public SimPhonebookException(@ErrorCode int errorCode) {
            this(errorCode, null);
        }

        public SimPhonebookException(@ErrorCode int errorCode, @Nullable String message) {
            this(errorCode, message, (Throwable) null);
        }

        public SimPhonebookException(@ErrorCode int errorCode, @Nullable String message,
                @Nullable Throwable cause) {
            this(errorCode, message, cause, new ContentValues());
        }

        public SimPhonebookException(@ErrorCode int errorCode, @Nullable String message,
                @NonNull ContentValues sanitizedValues) {
            this(errorCode, message, null, sanitizedValues);
        }

        private SimPhonebookException(@NonNull Parcel in) {
            this(in.readInt(), in.readString(), null,
                    in.readParcelable(ContentValues.class.getClassLoader()));
        }

        private SimPhonebookException(@ErrorCode int errorCode,
                @Nullable String message,
                @Nullable Throwable cause,
                ContentValues sanitizedValues) {
            super(message != null ? message : getErrorName(errorCode), cause);
            this.mErrorCode = errorCode;
            this.mSanitizedValues = sanitizedValues;
        }

        /** Returns a then name of the provided error code. */
        @NonNull
        public static String getErrorName(@ErrorCode int errorCode) {
            switch (errorCode) {
                case ERROR_UNSPECIFIED:
                    return "ERROR_UNSPECIFIED";
                case ERROR_MISSING_SIM:
                    return "ERROR_MISSING_SIM";
                case ERROR_UNSUPPORTED_EF:
                    return "ERROR_UNSUPPORTED_EF";
                case ERROR_EF_FULL:
                    return "ERROR_EF_FULL";
                case ERROR_INVALID_DATA:
                    return "ERROR_INVALID_DATA";
                default:
                    return "UNRECOGNIZED";
            }
        }

        /** Returns an error code indicating the reason for the failure. */
        @ErrorCode
        public int getErrorCode() {
            return mErrorCode;
        }

        /**
         * Returns a sanitized copy of the values that were passed for an operation in the case
         * that the error code was {@link #ERROR_INVALID_DATA}.
         *
         * <p>These values will include only fields and characters that are supported by the SIM
         * that they are being saved to. The original values will be truncated to the maximum
         * length supported by the SIM. In the case of {@link SimRecords#NAME} unsupported
         * characters will be replaced by spaces. In the case of {@link SimRecords#PHONE_NUMBER}
         * unsupported characters will be removed. Unsupported keys are omitted.
         *
         * <p>Comparing the original values against those returned by this method can be used to
         * detect unsupported input.
         */
        @NonNull
        public ContentValues getSanitizedValues() {
            return mSanitizedValues;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeInt(mErrorCode);
            dest.writeString(getMessage());
            dest.writeParcelable(mSanitizedValues, 0);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        /**
         * Annotation for the errors that may occur when performing SIM phonebook operations.
         *
         * @hide
         */
        @Retention(RetentionPolicy.SOURCE)
        @IntDef(
                prefix = {"ERROR"},
                value = {
                        ERROR_UNSPECIFIED,
                        ERROR_MISSING_SIM,
                        ERROR_UNSUPPORTED_EF,
                        ERROR_EF_FULL,
                        ERROR_INVALID_DATA,
                        ERROR_TIMEOUT
                })
        public @interface ErrorCode {
        }
    }
}
