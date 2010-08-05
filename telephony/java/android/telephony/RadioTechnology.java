package android.telephony;

/*
 * Copyright (C) 2010 The Android Open Source Project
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

/**
 * @hide
 * Radio technology constants
 */
public class RadioTechnology {

    /* should match those defined in ril.h */

    public static final int RADIO_TECH_UNKNOWN = 0;
    public static final int RADIO_TECH_GPRS = 1;
    public static final int RADIO_TECH_EDGE = 2;
    public static final int RADIO_TECH_UMTS = 3;
    public static final int RADIO_TECH_IS95A = 4;
    public static final int RADIO_TECH_IS95B = 5;
    public static final int RADIO_TECH_1xRTT = 6;
    public static final int RADIO_TECH_EVDO_0 = 7;
    public static final int RADIO_TECH_EVDO_A = 8;
    public static final int RADIO_TECH_HSDPA = 9;
    public static final int RADIO_TECH_HSUPA = 10;
    public static final int RADIO_TECH_HSPA = 11;
    public static final int RADIO_TECH_EVDO_B = 12;

    /**
     * @return true if radio technology is unknown or invalid.
     */
    public static boolean isUnknown(int rt) {
        return rt <= RADIO_TECH_UNKNOWN || rt > RADIO_TECH_EVDO_B;
    }

    /**
     * @return true if radio technology is 3GPP (gsm).
     */
    public static boolean isGsm(int rt) {
        return rt == RADIO_TECH_GPRS || rt == RADIO_TECH_EDGE || rt == RADIO_TECH_UMTS
                || rt == RADIO_TECH_HSDPA || rt == RADIO_TECH_HSUPA || rt == RADIO_TECH_HSPA;
    }

    /**
     * @return true if radio technology is 3GPP2 (cdma).
     */
    public static boolean isCdma(int rt) {
        return rt == RADIO_TECH_IS95A || rt == RADIO_TECH_IS95B || rt == RADIO_TECH_1xRTT
                || rt == RADIO_TECH_EVDO_0 || rt == RADIO_TECH_EVDO_A || rt == RADIO_TECH_EVDO_B;
    }

    /**
     * @return true if radio technology is 3GPP2 (cdma) EvDo Rev. 0, A or B.
     */
    public static boolean isEvdo(int rt) {
        return rt == RADIO_TECH_EVDO_0 || rt == RADIO_TECH_EVDO_A || rt == RADIO_TECH_EVDO_B;
    }

    /**
     * @return name of the radio technology.
     */
    public static String toString(int rt) {
        String ret = "UNKNOWN";
        switch (rt) {
            case RADIO_TECH_UNKNOWN:
                ret = "UNKNOWN";
                break;
            case RADIO_TECH_GPRS:
                ret = "GPRS";
                break;
            case RADIO_TECH_EDGE:
                ret = "EDGE";
                break;
            case RADIO_TECH_UMTS:
                ret = "UMTS";
                break;
            case RADIO_TECH_IS95A:
                ret = "IS95A";
                break;
            case RADIO_TECH_IS95B:
                ret = "IS95B";
                break;
            case RADIO_TECH_1xRTT:
                ret = "1xRTT";
                break;
            case RADIO_TECH_EVDO_0:
                ret = "EvDo Rev. 0";
                break;
            case RADIO_TECH_EVDO_A:
                ret = "EvDo Rev. A";
                break;
            case RADIO_TECH_HSDPA:
                ret = "HSDPA";
                break;
            case RADIO_TECH_HSUPA:
                ret = "HSUPA";
                break;
            case RADIO_TECH_HSPA:
                ret = "HSPA";
                break;
            case RADIO_TECH_EVDO_B:
                ret = "EvDo Rev. B";
                break;
            default:
        }
        return ret;
    }
}
