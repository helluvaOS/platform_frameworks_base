package android.nfc;

import android.content.ComponentName;

/**
 * @hide
 */
oneway interface IPreferredServiceStateListener {
    void onPreferredServiceChanged(in ComponentName componentName, int userId);
}