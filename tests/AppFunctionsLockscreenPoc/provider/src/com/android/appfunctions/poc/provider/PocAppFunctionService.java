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

package com.android.appfunctions.poc.provider;

import android.annotation.NonNull;
import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionService;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.appsearch.GenericDocument;
import android.content.pm.SigningInfo;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.util.Log;

/**
 * Simple {@link AppFunctionService} exposing the {@code echo} function for testing lockscreen
 * AppFunction restrictions.
 */
public class PocAppFunctionService extends AppFunctionService {
    private static final String TAG = "PocAppFunctionProvider";

    @Override
    public void onExecuteFunction(
            @NonNull ExecuteAppFunctionRequest request,
            @NonNull String callingPackage,
            @NonNull SigningInfo callingPackageSigningInfo,
            @NonNull CancellationSignal cancellationSignal,
            @NonNull OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException> callback) {
        String functionId = request.getFunctionIdentifier();
        Log.i(TAG, "onExecuteFunction invoked: functionId=" + functionId);
        if (!"echo".equals(functionId)) {
            callback.onError(
                    new AppFunctionException(
                            AppFunctionException.ERROR_FUNCTION_NOT_FOUND,
                            "Unknown function: " + functionId));
            return;
        }
        String inputMessage = request.getParameters().getPropertyString("message");
        if (inputMessage == null) {
            inputMessage = "Hello from caller";
        }
        GenericDocument resultDoc =
                new GenericDocument.Builder<>("", "", "")
                        .setPropertyString(
                                ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE,
                                "Echo from PocAppFunctionProvider: " + inputMessage)
                        .build();
        callback.onResult(new ExecuteAppFunctionResponse(resultDoc));
    }
}
