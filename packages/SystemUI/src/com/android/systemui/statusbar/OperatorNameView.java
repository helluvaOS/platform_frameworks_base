/*
 * Copyright (C) 2017 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */

package com.android.systemui.statusbar;

import android.content.Context;
<<<<<<< HEAD   (841350 Merge changes from topic "remove-fde")
=======
import android.graphics.Rect;
import android.os.AsyncTask;
import android.os.Bundle;
import android.telephony.ServiceState;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
>>>>>>> CHANGE (839f0f Add carrier config support to operator name in statusbar)
import android.text.TextUtils;
import android.util.AttributeSet;
import android.widget.TextView;

import com.android.settingslib.WirelessUtils;
<<<<<<< HEAD   (841350 Merge changes from topic "remove-fde")
=======
import com.android.systemui.Dependency;
import com.android.systemui.demomode.DemoModeCommandReceiver;
import com.android.systemui.plugins.DarkIconDispatcher;
import com.android.systemui.plugins.DarkIconDispatcher.DarkReceiver;
import com.android.systemui.statusbar.policy.NetworkController;
import com.android.systemui.statusbar.policy.NetworkController.IconState;
import com.android.systemui.statusbar.policy.NetworkController.SignalCallback;
import com.android.systemui.tuner.TunerService;
import com.android.systemui.tuner.TunerService.Tunable;
import com.android.systemui.util.CarrierConfigTracker;
>>>>>>> CHANGE (839f0f Add carrier config support to operator name in statusbar)


/** Shows the operator name */
<<<<<<< HEAD   (841350 Merge changes from topic "remove-fde")
public class OperatorNameView extends TextView {
=======
public class OperatorNameView extends TextView implements DemoModeCommandReceiver, DarkReceiver,
        SignalCallback, Tunable {

    private static final String KEY_SHOW_OPERATOR_NAME = "show_operator_name";

    private KeyguardUpdateMonitor mKeyguardUpdateMonitor;
    private CarrierConfigTracker mCarrierConfigTracker;
>>>>>>> CHANGE (839f0f Add carrier config support to operator name in statusbar)
    private boolean mDemoMode;

    public OperatorNameView(Context context) {
        this(context, null);
    }

    public OperatorNameView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public OperatorNameView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
    }

<<<<<<< HEAD   (841350 Merge changes from topic "remove-fde")
    void setDemoMode(boolean demoMode) {
        mDemoMode = demoMode;
=======
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mKeyguardUpdateMonitor = Dependency.get(KeyguardUpdateMonitor.class);
        mKeyguardUpdateMonitor.registerCallback(mCallback);
        mCarrierConfigTracker = Dependency.get(CarrierConfigTracker.class);
        Dependency.get(DarkIconDispatcher.class).addDarkReceiver(this);
        Dependency.get(NetworkController.class).addCallback(this);
        Dependency.get(TunerService.class).addTunable(this, KEY_SHOW_OPERATOR_NAME);
>>>>>>> CHANGE (839f0f Add carrier config support to operator name in statusbar)
    }

    void update(boolean showOperatorName, boolean hasMobile,
            List<OperatorNameViewController.SubInfo> subs) {
        setVisibility(showOperatorName ? VISIBLE : GONE);

        boolean airplaneMode = WirelessUtils.isAirplaneModeOn(mContext);
        if (!hasMobile || airplaneMode) {
            setText(null);
            setVisibility(GONE);
            return;
        }

        if (!mDemoMode) {
            updateText(subs);
        }
    }

<<<<<<< HEAD   (841350 Merge changes from topic "remove-fde")
    void updateText(List<OperatorNameViewController.SubInfo> subs) {
        CharSequence displayText = null;
        final int N = subs.size();
        for (int i = 0; i < N; i++) {
            OperatorNameViewController.SubInfo subInfo = subs.get(i);
            CharSequence carrierName = subs.get(i).getCarrierName();
            if (!TextUtils.isEmpty(carrierName) && subInfo.simReady()) {
                if (subInfo.stateInService()) {
                    displayText = subInfo.getCarrierName();
                    break;
=======
    private void updateText() {
        // Do the binder calls in background
        AsyncTask<Void, Void, CharSequence> task =
                new AsyncTask<Void, Void, CharSequence>() {
            @Override
            protected CharSequence doInBackground(Void... args) {
                CharSequence displayText = null;
                int defaultDataSubId = SubscriptionManager.getDefaultDataSubscriptionId();
                int simState = mKeyguardUpdateMonitor.getSimState(defaultDataSubId);
                final SubscriptionInfo subInfo = mKeyguardUpdateMonitor
                        .getSubscriptionInfoForSubId(defaultDataSubId);
                CharSequence carrierName = null;
                if (subInfo != null && mCarrierConfigTracker
                        .getShowOperatorNameInStatusBarConfig(defaultDataSubId)) {
                    carrierName = subInfo.getCarrierName();
>>>>>>> CHANGE (839f0f Add carrier config support to operator name in statusbar)
                }
                if (!TextUtils.isEmpty(carrierName)
                        && simState == TelephonyManager.SIM_STATE_READY) {
                    ServiceState ss = mKeyguardUpdateMonitor.getServiceState(defaultDataSubId);
                    if (ss != null && ss.getState() == ServiceState.STATE_IN_SERVICE) {
                        displayText = carrierName;
                    }
                }
                return displayText;
            }
            @Override
            protected void onPostExecute(CharSequence displayText) {
                setText(displayText);
            }
        };
        task.execute();
    }
}
