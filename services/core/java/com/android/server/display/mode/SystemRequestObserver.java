/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.display.mode;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Slog;
import android.util.SparseArray;
import android.view.Display;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * SystemRequestObserver responsible for handling system requests to filter allowable display
 * modes
 */
class SystemRequestObserver {
    private static final String TAG = "SystemRequestObserver";

    private final VotesStorage mVotesStorage;

    private final IBinder.DeathRecipient mDeathRecipient = new IBinder.DeathRecipient() {
        @Override
        public void binderDied() {
            // noop, binderDied(@NonNull IBinder who) is overridden
        }
        @Override
        public void binderDied(@NonNull IBinder who) {
            Slog.d(TAG, "binder died: " + who);
            removeSystemRequestedVotes(who);
            who.unlinkToDeath(mDeathRecipient, 0);
        }
    };

    private final Object mLock = new Object();
    @GuardedBy("mLock")
    private final Map<IBinder, SparseArray<List<Integer>>> mDisplaysRestrictions = new HashMap<>();
    @GuardedBy("mLock")
    private final Map<IBinder, SparseArray<float[]>> mDisplaysRefreshRateSpans = new HashMap<>();

    SystemRequestObserver(VotesStorage storage) {
        mVotesStorage = storage;
    }

    /**
     * The lowest and the highest physical refresh rate of the given modes, as {lowest, highest},
     * or {@code null} if none of the mode ids is known.
     */
    @Nullable
    static float[] physicalRefreshRateSpan(@Nullable Display.Mode[] modes, int[] modeIds) {
        if (modes == null) {
            return null;
        }
        float lowest = Float.POSITIVE_INFINITY;
        float highest = 0f;
        for (int modeId : modeIds) {
            for (Display.Mode mode : modes) {
                if (mode.getModeId() == modeId) {
                    lowest = Math.min(lowest, mode.getRefreshRate());
                    highest = Math.max(highest, mode.getRefreshRate());
                }
            }
        }
        return highest > 0f ? new float[] {lowest, highest} : null;
    }

    /**
     * Restricts the physical refresh rate to {lowest, highest}, or removes the request if
     * {@code span} is null. Display panels without adaptive refresh rate use this instead of
     * a list of supported modes, because the display mode director passes only refresh rate
     * ranges to SurfaceFlinger.
     */
    void requestPhysicalRefreshRateSpan(IBinder token, int displayId, @Nullable float[] span) {
        if (span == null) {
            removeRefreshRateSpanVote(token, displayId);
        } else {
            addRefreshRateSpanVote(token, displayId, span);
        }
    }

    void requestDisplayModes(IBinder token, int displayId, @Nullable int[] modeIds) {
        if (modeIds == null) {
            removeSystemRequestedVote(token, displayId);
        } else {
            addSystemRequestedVote(token, displayId, modeIds);
        }
    }

    private void addSystemRequestedVote(IBinder token, int displayId, @NonNull int[] modeIds) {
        try {
            boolean needLinkToDeath = false;
            List<Integer> modeIdsList = new ArrayList<>();
            for (int mode: modeIds) {
                modeIdsList.add(mode);
            }
            synchronized (mLock) {
                needLinkToDeath = !isTokenTrackedLocked(token);
                SparseArray<List<Integer>> modesByDisplay = mDisplaysRestrictions.get(token);
                if (modesByDisplay == null) {
                    modesByDisplay = new SparseArray<>();
                    mDisplaysRestrictions.put(token, modesByDisplay);
                }

                modesByDisplay.put(displayId, modeIdsList);
                updateStorageLocked(displayId);
            }
            if (needLinkToDeath) {
                Slog.d(TAG, "binder linking to death: " + token);
                token.linkToDeath(mDeathRecipient, 0);
            }
        } catch (RemoteException re) {
            Slog.d(TAG, "linking to death failed: " + token, re);
            removeSystemRequestedVotes(token);
        }
    }

    private void removeSystemRequestedVote(IBinder token, int displayId) {
        boolean needToUnlink = false;
        synchronized (mLock) {
            SparseArray<List<Integer>> modesByDisplay = mDisplaysRestrictions.get(token);
            if (modesByDisplay != null && modesByDisplay.size() > 0) {
                modesByDisplay.remove(displayId);
                needToUnlink = !isTokenTrackedLocked(token);
                updateStorageLocked(displayId);
            }
        }
        if (needToUnlink) {
            try {
                Slog.d(TAG, "binder unlinking to death: " + token);
                token.unlinkToDeath(mDeathRecipient, 0);
            } catch (NoSuchElementException e) {
                Slog.d(TAG, "unlinking to death failed: " + token, e);
            }
        }
    }

    private void addRefreshRateSpanVote(IBinder token, int displayId, @NonNull float[] span) {
        try {
            boolean needLinkToDeath = false;
            synchronized (mLock) {
                needLinkToDeath = !isTokenTrackedLocked(token);
                SparseArray<float[]> spansByDisplay = mDisplaysRefreshRateSpans.get(token);
                if (spansByDisplay == null) {
                    spansByDisplay = new SparseArray<>();
                    mDisplaysRefreshRateSpans.put(token, spansByDisplay);
                }

                spansByDisplay.put(displayId, new float[] {span[0], span[1]});
                updateStorageLocked(displayId);
            }
            if (needLinkToDeath) {
                Slog.d(TAG, "binder linking to death: " + token);
                token.linkToDeath(mDeathRecipient, 0);
            }
        } catch (RemoteException re) {
            Slog.d(TAG, "linking to death failed: " + token, re);
            removeSystemRequestedVotes(token);
        }
    }

    private void removeRefreshRateSpanVote(IBinder token, int displayId) {
        boolean needToUnlink = false;
        synchronized (mLock) {
            SparseArray<float[]> spansByDisplay = mDisplaysRefreshRateSpans.get(token);
            if (spansByDisplay != null && spansByDisplay.size() > 0) {
                spansByDisplay.remove(displayId);
                needToUnlink = !isTokenTrackedLocked(token);
                updateStorageLocked(displayId);
            }
        }
        if (needToUnlink) {
            try {
                Slog.d(TAG, "binder unlinking to death: " + token);
                token.unlinkToDeath(mDeathRecipient, 0);
            } catch (NoSuchElementException e) {
                Slog.d(TAG, "unlinking to death failed: " + token, e);
            }
        }
    }

    private void removeSystemRequestedVotes(IBinder token) {
        synchronized (mLock) {
            SparseArray<List<Integer>> removed = mDisplaysRestrictions.remove(token);
            if (removed != null) {
                for (int i = 0; i < removed.size(); i++) {
                    updateStorageLocked(removed.keyAt(i));
                }
            }
            SparseArray<float[]> removedSpans = mDisplaysRefreshRateSpans.remove(token);
            if (removedSpans != null) {
                for (int i = 0; i < removedSpans.size(); i++) {
                    updateStorageLocked(removedSpans.keyAt(i));
                }
            }
        }
    }

    @GuardedBy("mLock")
    private boolean isTokenTrackedLocked(IBinder token) {
        SparseArray<List<Integer>> modesByDisplay = mDisplaysRestrictions.get(token);
        SparseArray<float[]> spansByDisplay = mDisplaysRefreshRateSpans.get(token);
        return (modesByDisplay != null && modesByDisplay.size() > 0)
                || (spansByDisplay != null && spansByDisplay.size() > 0);
    }

    @GuardedBy("mLock")
    private void updateStorageLocked(int displayId) {
        List<Integer> modeIds = new ArrayList<>();
        boolean[] modesFound = new boolean[1];

        mDisplaysRestrictions.forEach((key, value) -> {
            List<Integer> modesForDisplay = value.get(displayId);
            if (modesForDisplay != null) {
                if (!modesFound[0]) {
                    modeIds.addAll(modesForDisplay);
                    modesFound[0] = true;
                } else {
                    modeIds.retainAll(modesForDisplay);
                }
            }
        });

        // The requested spans narrow each other: the highest lowest rate and the lowest highest rate.
        float spanMin = 0f;
        float spanMax = Float.POSITIVE_INFINITY;
        boolean spanFound = false;
        for (SparseArray<float[]> spansByDisplay : mDisplaysRefreshRateSpans.values()) {
            float[] span = spansByDisplay.get(displayId);
            if (span != null) {
                spanFound = true;
                spanMin = Math.max(spanMin, span[0]);
                spanMax = Math.min(spanMax, span[1]);
            }
        }

        List<Vote> votes = new ArrayList<>();
        if (modesFound[0]) {
            votes.add(Vote.forSupportedModes(modeIds));
        }
        if (spanFound) {
            votes.add(Vote.forPhysicalRefreshRates(spanMin, spanMax));
            // A pinned panel rate needs a pinned render rate too. The user's peak render frame
            // rate would otherwise hold the apps at a rate that does not divide the panel rate,
            // for example 90 fps on a 120 Hz panel, and SurfaceFlinger would fall back to 60 fps.
            votes.add(Vote.forRenderFrameRates(spanMin == spanMax ? spanMin : 0f, spanMax));
        }
        mVotesStorage.updateVote(displayId, Vote.PRIORITY_SYSTEM_REQUESTED_MODES,
                Vote.forVotes(votes));
    }
}
