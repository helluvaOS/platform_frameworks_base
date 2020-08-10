/**
 * Copyright 2020 The Android Open Source Project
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

package android.telephony.data;

import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;


/**
 * Class that stores information specific to NR QOS.
 * @hide
 */
public final class EpsQos extends Qos{

    int qosClassId;

    EpsQos(@NonNull android.hardware.radio.V1_6.EpsQos qos) {
        super(qos.downlink, qos.uplink);
        qosClassId = qos.qci;
    }

    private EpsQos(Parcel source) {
        super(source);
        this.qosClassId = source.readInt();
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        super.writeToParcel(dest, flags);
        dest.writeInt(qosClassId);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), qosClassId);
    }

    public static final @NonNull Parcelable.Creator<EpsQos> CREATOR =
            new Parcelable.Creator<EpsQos>() {
                @Override
                public EpsQos createFromParcel(Parcel source) {
                    return new EpsQos(source);
                }

                @Override
                public EpsQos[] newArray(int size) {
                    return new EpsQos[size];
                }
            };
}
