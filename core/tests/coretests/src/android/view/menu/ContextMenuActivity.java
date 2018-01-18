/*
 * Copyright (C) 2018 The Android Open Source Project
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

package android.view.menu;

import android.app.Activity;
import android.os.Bundle;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.ViewGroup.MarginLayoutParams;
import android.widget.LinearLayout;
import android.widget.TextView;

public class ContextMenuActivity extends Activity {

    private LinearLayout mTargetLtr;
    private LinearLayout mTargetRtl;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout container = new LinearLayout(this);
        container.setLayoutParams(
                new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        container.setOrientation(LinearLayout.VERTICAL);
        setContentView(container);

        mTargetLtr = addTarget(container, View.LAYOUT_DIRECTION_LTR, "LTR");
        mTargetRtl = addTarget(container, View.LAYOUT_DIRECTION_RTL, "RTL");

    }

    private LinearLayout addTarget(LinearLayout container, int layoutDirection, String labelText) {
        MarginLayoutParams lp =
                new MarginLayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        int margin = getResources().getDisplayMetrics().widthPixels / 4;
        lp.leftMargin = lp.rightMargin = margin;

        LinearLayout target = new LinearLayout(this);
        target.setLayoutDirection(layoutDirection);
        target.setLayoutParams(lp);

        TextView text = new TextView(this);
        text.setText(labelText);
        target.addView(text);

        registerForContextMenu(target);
        container.addView(target);
        return target;
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
        menu.add("Item");
        menu.addSubMenu("Submenu").add("Subitem");
    }

    public View getTargetLtr() {
        return mTargetLtr;
    }

    public View getTargetRtl() {
        return mTargetRtl;
    }
}
