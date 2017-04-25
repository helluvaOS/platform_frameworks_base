/*
 * Copyright (C) 2017 The Android Open Source Project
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
 * limitations under the License
 */

package android.telephony.mbms;

import android.content.Intent;
import android.net.Uri;

/** @hide */
public class DownloadRequestBuilder {
    private int id;
    private FileServiceInfo serviceInfo;
    private Uri source;
    private Uri dest;
    private int sub;
    private String appIntent;

    public DownloadRequestBuilder setId(int id) {
        this.id = id;
        return this;
    }

    public DownloadRequestBuilder setServiceInfo(FileServiceInfo serviceInfo) {
        this.serviceInfo = serviceInfo;
        return this;
    }

    public DownloadRequestBuilder setSource(Uri source) {
        this.source = source;
        return this;
    }

    public DownloadRequestBuilder setDest(Uri dest) {
        this.dest = dest;
        return this;
    }

    public DownloadRequestBuilder setSub(int sub) {
        this.sub = sub;
        return this;
    }

    public DownloadRequestBuilder setAppIntent(Intent intent) {
        this.appIntent = intent.toUri(0);
        return this;
    }

    public DownloadRequest createDownloadRequest() {
        return new DownloadRequest(id, serviceInfo, source, dest, sub, appIntent);
    }
}