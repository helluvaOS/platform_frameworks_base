/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.appfunctions.poc.caller;

import android.annotation.NonNull;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionManager;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.appsearch.GenericDocument;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Simple test activity that calls {@code com.android.appfunctions.poc.provider}'s {@code echo}
 * AppFunction and displays the result or {@link AppFunctionException} error code.
 */
public class CallerActivity extends Activity {
    public static final String TAG = "PocAppFunctionCaller";
    public static final String EXTRA_AUTO_EXECUTE = "auto_execute";
    private static final String TARGET_PACKAGE = "com.android.appfunctions.poc.provider";
    private static final String FUNCTION_ID = "echo";

    private TextView mStatusView;
    private TextView mResultView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 96, 48, 48);
        root.setGravity(Gravity.TOP);

        TextView titleView = new TextView(this);
        titleView.setText("PoC AppFunction Caller");
        titleView.setTextSize(22f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleView);

        mStatusView = new TextView(this);
        mStatusView.setTextSize(15f);
        mStatusView.setPadding(0, 24, 0, 24);
        root.addView(mStatusView);

        Button executeBtn = new Button(this);
        executeBtn.setText("Execute AppFunction (echo)");
        executeBtn.setOnClickListener(v -> executeEchoFunction());
        root.addView(executeBtn);

        mResultView = new TextView(this);
        mResultView.setTextSize(16f);
        mResultView.setTypeface(Typeface.MONOSPACE);
        mResultView.setPadding(0, 32, 0, 0);
        mResultView.setText("Result: (not executed yet)");
        root.addView(mResultView);

        setContentView(root);
        refreshStatus();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        refreshStatus();
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void handleIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra(EXTRA_AUTO_EXECUTE, false)) {
            executeEchoFunction();
        }
    }

    private void refreshStatus() {
        KeyguardManager km = getSystemService(KeyguardManager.class);
        boolean isLocked = km != null && km.isKeyguardLocked();
        int settingVal =
                Settings.Secure.getInt(
                        getContentResolver(),
                        Settings.Secure.LOCKSCREEN_DISABLE_APP_FUNCTIONS,
                        0);
        String status =
                "Target: "
                        + TARGET_PACKAGE
                        + "\nFunction: "
                        + FUNCTION_ID
                        + "\nKeyguard locked: "
                        + isLocked
                        + "\nlockscreen_disable_app_functions: "
                        + settingVal;
        mStatusView.setText(status);
    }

    private void executeEchoFunction() {
        refreshStatus();
        AppFunctionManager manager = getSystemService(AppFunctionManager.class);
        if (manager == null) {
            mResultView.setText("ERROR: AppFunctionManager is null");
            return;
        }
        GenericDocument params =
                new GenericDocument.Builder<>("", "", "")
                        .setPropertyString("message", "Hello from PoC Caller!")
                        .build();
        ExecuteAppFunctionRequest request =
                new ExecuteAppFunctionRequest.Builder(TARGET_PACKAGE, FUNCTION_ID)
                        .setParameters(params)
                        .build();

        mResultView.setTextColor(Color.GRAY);
        mResultView.setText("Executing...");

        manager.executeAppFunction(
                request,
                getMainExecutor(),
                new CancellationSignal(),
                new OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException>() {
                    @Override
                    public void onResult(@NonNull ExecuteAppFunctionResponse result) {
                        String returnVal =
                                result.getResultDocument()
                                        .getPropertyString(
                                                ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE);
                        String msg = "SUCCESS\nreturnValue: " + returnVal;
                        Log.i(TAG, "executeAppFunction result: " + msg.replace('\n', ' '));
                        mResultView.setTextColor(Color.rgb(0, 128, 0));
                        mResultView.setText(msg);
                        refreshStatus();
                    }

                    @Override
                    public void onError(@NonNull AppFunctionException error) {
                        int code = error.getErrorCode();
                        String codeName =
                                (code == AppFunctionException.ERROR_DISABLED_ON_LOCKSCREEN)
                                        ? "ERROR_DISABLED_ON_LOCKSCREEN"
                                        : "ERROR_" + code;
                        String msg =
                                "FAILED with AppFunctionException\n"
                                        + "errorCode: "
                                        + code
                                        + " ("
                                        + codeName
                                        + ")\n"
                                        + "errorMessage: "
                                        + error.getErrorMessage();
                        Log.i(TAG, "executeAppFunction error: " + msg.replace('\n', ' '));
                        mResultView.setTextColor(Color.rgb(180, 0, 0));
                        mResultView.setText(msg);
                        refreshStatus();
                    }
                });
    }
}
