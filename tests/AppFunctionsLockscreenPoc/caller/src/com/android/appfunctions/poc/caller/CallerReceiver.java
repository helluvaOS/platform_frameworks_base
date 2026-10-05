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
import android.app.KeyguardManager;
import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionManager;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.appsearch.GenericDocument;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.provider.Settings;
import android.util.Log;

/**
 * BroadcastReceiver allowing headless execution of the {@code echo} AppFunction while the device
 * is on the lockscreen without needing an activity in the foreground.
 */
public class CallerReceiver extends BroadcastReceiver {
    private static final String TAG = "PocAppFunctionCaller";
    private static final String TARGET_PACKAGE = "com.android.appfunctions.poc.provider";
    private static final String FUNCTION_ID = "echo";

    @Override
    public void onReceive(Context context, Intent intent) {
        final PendingResult pendingResult = goAsync();
        KeyguardManager km = context.getSystemService(KeyguardManager.class);
        boolean isLocked = km != null && km.isKeyguardLocked();
        int settingVal =
                Settings.Secure.getInt(
                        context.getContentResolver(),
                        Settings.Secure.LOCKSCREEN_DISABLE_APP_FUNCTIONS,
                        0);
        Log.i(
                TAG,
                "CallerReceiver triggered: isKeyguardLocked="
                        + isLocked
                        + ", lockscreen_disable_app_functions="
                        + settingVal);

        AppFunctionManager manager = context.getSystemService(AppFunctionManager.class);
        if (manager == null) {
            Log.e(TAG, "AppFunctionManager is null");
            pendingResult.finish();
            return;
        }

        GenericDocument params =
                new GenericDocument.Builder<>("", "", "")
                        .setPropertyString("message", "Broadcast ping")
                        .build();
        ExecuteAppFunctionRequest request =
                new ExecuteAppFunctionRequest.Builder(TARGET_PACKAGE, FUNCTION_ID)
                        .setParameters(params)
                        .build();

        manager.executeAppFunction(
                request,
                context.getMainExecutor(),
                new CancellationSignal(),
                new OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException>() {
                    @Override
                    public void onResult(@NonNull ExecuteAppFunctionResponse result) {
                        String returnVal =
                                result.getResultDocument()
                                        .getPropertyString(
                                                ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE);
                        Log.i(TAG, "RESULT_SUCCESS: returnValue=" + returnVal);
                        pendingResult.setResultCode(0);
                        pendingResult.setResultData("SUCCESS: " + returnVal);
                        pendingResult.finish();
                    }

                    @Override
                    public void onError(@NonNull AppFunctionException error) {
                        Log.i(
                                TAG,
                                "RESULT_ERROR: errorCode="
                                        + error.getErrorCode()
                                        + ", errorMessage="
                                        + error.getErrorMessage());
                        pendingResult.setResultCode(error.getErrorCode());
                        pendingResult.setResultData(
                                "ERROR("
                                        + error.getErrorCode()
                                        + "): "
                                        + error.getErrorMessage());
                        pendingResult.finish();
                    }
                });
    }
}
