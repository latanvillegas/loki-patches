/*
 * Copyright (C) 2026 Lokesh Sparrow
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package app.loki.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import app.linkedin.extension.I18n;
import app.linkedin.extension.MaterialYou;

/**
 * Multi-select delete and archive engine for ChatGPT's sidebar conversations.
 *
 * <p>Injects "Select" ("Seleccionar") into ChatGPT's native sidebar conversation context menu,
 * collects visible {@code sjd0} conversation items, and invokes {@code y6v.R} (delete) or
 * {@code y6v.M} (archive) sequentially with real server confirmation via Kotlin continuations.
 */
@SuppressWarnings("unused")
public final class BulkChatDelete {
    private static final String SWITCH_KEY = "chatgpt_bulkdelete";
    private static final String ICON_FILE =
            "composeResources/com.openai.kmp.platform.design.resources/drawable/ds_square_checkmark_regular_24.xml";

    private static final Map<String, ChatItem> OBSERVED_ITEMS = new LinkedHashMap<>();
    private static volatile WeakReference<Object> viewModelRef = new WeakReference<>(null);
    private static volatile Object menuIconCache;
    private static volatile int activeVmIdentity = 0;
    private static final AtomicBoolean BATCH_RUNNING = new AtomicBoolean(false);

    private enum SidebarState { PRESENT, ABSENT, UNKNOWN }
    private enum OpOutcome { SUCCESS, FAILED, INDETERMINATE }
    private enum LockState { LOCKED, UNLOCKED, UNKNOWN }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private BulkChatDelete() {
    }

    static final class ChatItem {
        final String id;
        final String key;
        final String title;
        final Object rawItem;
        final LockState lockState;

        ChatItem(String id, String key, String title, Object rawItem, LockState lockState) {
            this.id = id;
            this.key = key;
            this.title = title;
            this.rawItem = rawItem;
            this.lockState = lockState;
        }
    }

    // ---------------------------------------------------------------- Hooks called from DEX

    /** Called at the end of {@code y6v.<init>} to keep a reference to the active HistoryViewModel. */
    public static void setViewModel(Object vm) {
        if (vm != null) {
            int id = System.identityHashCode(vm);
            if (id != activeVmIdentity) {
                synchronized (OBSERVED_ITEMS) { OBSERVED_ITEMS.clear(); }
                activeVmIdentity = id;
            }
            viewModelRef = new WeakReference<>(vm);
        }
    }

    /** Called at entry of {@code jzc.l} (HistorySidebarItem) for each rendered conversation row. */
    public static void observeSidebarItem(Object sjd0) {
        if (sjd0 == null) return;
        try {
            Class<?> cls = sjd0.getClass();
            String id = readString(cls, sjd0, "a");
            if (id == null || id.isEmpty()) return;
            String title = readString(cls, sjd0, "b");
            String key = readString(cls, sjd0, "y");
            LockState lockState = resolveLockState(sjd0);
            synchronized (OBSERVED_ITEMS) {
                OBSERVED_ITEMS.put(id, new ChatItem(
                        id,
                        key != null ? key : id,
                        (title != null && !title.isEmpty()) ? title : id,
                        sjd0,
                        lockState
                ));
            }
        } catch (Throwable t) {
            logError("BulkChatDelete observeSidebarItem", t);
        }
    }

    private static LockState resolveLockState(Object sjd0) {
        if (sjd0 == null) return LockState.UNKNOWN;
        try {
            Field f = sjd0.getClass().getDeclaredField("o");
            f.setAccessible(true);
            return f.getBoolean(sjd0) ? LockState.LOCKED : LockState.UNLOCKED;
        } catch (Throwable t) {
            logError("BulkChatDelete resolveLockState", t);
            return LockState.UNKNOWN;
        }
    }

    /** Called inside {@code kjd0.invoke(LazyListScope)} to add "Select" to the conversation menu. */
    public static void menu(Object source, Object builder) {
        if (!ChatGPTExtras.on(SWITCH_KEY)) return;
        try {
            Activity activity = ChatGPTExport.currentActivity();
            if (activity == null) return;
            int label = activity.getResources().getIdentifier("loki_bulk_select", "string", activity.getPackageName());
            ClassLoader loader = builder.getClass().getClassLoader();
            Method add = findMenuBuilderMethod(loader, builder);
            LokiLog.debug(activity, "BulkChatDelete menu: switch=" + ChatGPTExtras.on(SWITCH_KEY) + ", label=" + label + ", add=" + (add != null));
            if (label == 0 || add == null) return;

            final String initialId = readString(source.getClass(), source, "g");
            final Object dismissController = readField(source.getClass(), source, "c");

            Class<?> function0 = Class.forName("kotlin.jvm.functions.Function0", true, loader);
            Object click = Proxy.newProxyInstance(loader, new Class<?>[] {function0}, (proxy, method, args) -> {
                if ("invoke".equals(method.getName())) {
                    dismissNativeMenu(dismissController);
                    MAIN.post(() -> {
                        Activity act = ChatGPTExport.currentActivity();
                        if (act != null) showMultiSelectDialog(act, initialId);
                    });
                    return unit(loader);
                }
                return defaultObjectMethod(proxy, method, args);
            });
            add.setAccessible(true);
            add.invoke(null, builder, label, click, false, false, false, false, false,
                    menuIcon(loader), 0, null, 1788);
        } catch (Throwable t) {
            logError("BulkChatDelete menu", t);
        }
    }

    private static void dismissNativeMenu(Object guu) {
        if (guu == null) return;
        try {
            Method dismiss = guu.getClass().getDeclaredMethod("a", boolean.class);
            dismiss.setAccessible(true);
            dismiss.invoke(guu, false);
        } catch (Throwable t) {
            logError("BulkChatDelete dismiss", t);
        }
    }

    // ---------------------------------------------------------------- Multi-select UI

    private static void showMultiSelectDialog(Activity activity, String initialId) {
        showMultiSelectDialog(activity, initialId, null);
    }

    private static void showMultiSelectDialog(Activity activity, String initialId, Set<String> presetSelection) {
        List<ChatItem> items = snapshotItems();
        if (items.isEmpty()) {
            Toast.makeText(activity, I18n.tr("No conversations available."), Toast.LENGTH_SHORT).show();
            return;
        }

        Theme theme = Theme.resolve(activity);
        Set<String> selectedIds = new LinkedHashSet<>();
        if (presetSelection != null) {
            for (ChatItem item : items) {
                if (item.lockState == LockState.UNLOCKED && presetSelection.contains(item.id)) {
                    selectedIds.add(item.id);
                }
            }
        } else if (initialId != null) {
            for (ChatItem item : items) {
                if ((initialId.equals(item.id) || initialId.equals(item.key)) && item.lockState == LockState.UNLOCKED) {
                    selectedIds.add(item.id);
                    break;
                }
            }
        }

        int pad = dp(activity, 16);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.background);
        bg.setCornerRadius(dp(activity, 20));
        bg.setStroke(dp(activity, 1), theme.border);
        root.setBackground(bg);

        TextView titleView = new TextView(activity);
        titleView.setText(I18n.tr("Multi-select conversations"));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        titleView.setTextColor(theme.ink);
        titleView.setTypeface(titleView.getTypeface(), android.graphics.Typeface.BOLD);
        root.addView(titleView);

        TextView countView = new TextView(activity);
        countView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        countView.setTextColor(theme.accent);
        countView.setPadding(0, dp(activity, 4), 0, dp(activity, 10));
        root.addView(countView);

        EditText searchInput = new EditText(activity);
        searchInput.setHint(I18n.tr("Search conversations"));
        searchInput.setHintTextColor(theme.inkMuted);
        searchInput.setTextColor(theme.ink);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchInput.setSingleLine(true);
        searchInput.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(theme.surface);
        searchBg.setCornerRadius(dp(activity, 10));
        searchInput.setBackground(searchBg);
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.bottomMargin = dp(activity, 8);
        root.addView(searchInput, searchLp);

        // Top controls: Select All / Deselect All + Cancel
        LinearLayout topControls = new LinearLayout(activity);
        topControls.setOrientation(LinearLayout.HORIZONTAL);
        topControls.setGravity(Gravity.CENTER_VERTICAL);
        topControls.setPadding(0, 0, 0, dp(activity, 8));

        Button selectAllBtn = styledButton(activity, I18n.tr("Select all"), theme.panel, theme.ink);
        Button cancelModeBtn = styledButton(activity, I18n.tr("Cancel"), theme.panel, theme.inkMuted);
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp.rightMargin = dp(activity, 8);
        topControls.addView(selectAllBtn, btnLp);
        topControls.addView(cancelModeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(topControls);

        // Scrollable conversation list
        ScrollView scroll = new ScrollView(activity);
        LinearLayout listLayout = new LinearLayout(activity);
        listLayout.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listLayout);
        int maxListHeight = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.45f);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxListHeight);
        root.addView(scroll, scrollLp);

        // Bottom actions: Archive Selected + Delete Selected
        LinearLayout bottomBar = new LinearLayout(activity);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setPadding(0, dp(activity, 12), 0, 0);

        Button archiveBtn = styledButton(activity, I18n.tr("Archive selected"), theme.panel, theme.ink);
        Button deleteBtn = styledButton(activity, I18n.tr("Delete selected"), 0xFFB91C1C, 0xFFFFFFFF);
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        actionLp.rightMargin = dp(activity, 8);
        bottomBar.addView(archiveBtn, actionLp);
        bottomBar.addView(deleteBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bottomBar);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(root)
                .setCancelable(true)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        final List<CheckBox> checkBoxes = new ArrayList<>();
        final List<View> rowViews = new ArrayList<>();
        final Runnable updateCounters = () -> {
            int n = selectedIds.size();
            int visibleSelected = 0;
            boolean anyUnlocked = false;
            boolean allUnlockedSelected = true;
            for (int i = 0; i < checkBoxes.size(); i++) {
                if (rowViews.get(i).getVisibility() != View.VISIBLE) continue;
                ChatItem it = (ChatItem) checkBoxes.get(i).getTag();
                if (selectedIds.contains(it.id)) {
                    visibleSelected++;
                }
                if (it.lockState == LockState.UNLOCKED) {
                    anyUnlocked = true;
                    if (!selectedIds.contains(it.id)) {
                        allUnlockedSelected = false;
                    }
                }
            }
            int hiddenSelected = n - visibleSelected;
            countView.setText(hiddenSelected > 0
                    ? I18n.f("%1$d selected (%2$d hidden)", n, hiddenSelected)
                    : I18n.f("%1$d selected", n));
            selectAllBtn.setText(I18n.tr(anyUnlocked && allUnlockedSelected ? "Deselect all" : "Select all"));
            deleteBtn.setEnabled(n > 0);
            archiveBtn.setEnabled(n > 0);
            deleteBtn.setAlpha(n > 0 ? 1f : 0.45f);
            archiveBtn.setAlpha(n > 0 ? 1f : 0.45f);
        };

        for (ChatItem item : items) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8));
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setColor(theme.surface);
            rowBg.setCornerRadius(dp(activity, 12));
            row.setBackground(rowBg);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(activity, 6);

            CheckBox cb = new CheckBox(activity);
            cb.setButtonTintList(ColorStateList.valueOf(item.lockState != LockState.UNLOCKED ? theme.inkMuted : theme.accent));
            cb.setEnabled(item.lockState == LockState.UNLOCKED);
            cb.setChecked(selectedIds.contains(item.id));
            cb.setTag(item);
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (item.lockState != LockState.UNLOCKED) {
                    buttonView.setChecked(false);
                    return;
                }
                if (isChecked) selectedIds.add(item.id);
                else selectedIds.remove(item.id);
                updateCounters.run();
            });
            checkBoxes.add(cb);

            TextView label = new TextView(activity);
            label.setText(item.lockState == LockState.LOCKED ? item.title + " (" + I18n.tr("Locked") + ")" : (item.lockState == LockState.UNKNOWN ? item.title + " (" + I18n.tr("State unavailable") + ")" : item.title));
            label.setTextColor(item.lockState != LockState.UNLOCKED ? theme.inkMuted : theme.ink);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            label.setMaxLines(2);
            LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lblLp.leftMargin = dp(activity, 8);

            row.addView(cb);
            row.addView(label, lblLp);
            row.setOnClickListener(v -> {
                if (item.lockState == LockState.UNLOCKED) cb.setChecked(!cb.isChecked());
            });
            rowViews.add(row);
            listLayout.addView(row, rowLp);
        }

        updateCounters.run();

        selectAllBtn.setOnClickListener(v -> {
            boolean anyUnlocked = false;
            boolean allSelected = true;
            for (int i = 0; i < checkBoxes.size(); i++) {
                if (rowViews.get(i).getVisibility() != View.VISIBLE) continue;
                ChatItem it = (ChatItem) checkBoxes.get(i).getTag();
                if (it.lockState == LockState.UNLOCKED) {
                    anyUnlocked = true;
                    if (!selectedIds.contains(it.id)) {
                        allSelected = false;
                        break;
                    }
                }
            }
            if (anyUnlocked && allSelected) {
                for (int i = 0; i < checkBoxes.size(); i++) {
                    if (rowViews.get(i).getVisibility() != View.VISIBLE) continue;
                    ChatItem it = (ChatItem) checkBoxes.get(i).getTag();
                    if (it.lockState == LockState.UNLOCKED) selectedIds.remove(it.id);
                }
            } else {
                for (int i = 0; i < checkBoxes.size(); i++) {
                    if (rowViews.get(i).getVisibility() != View.VISIBLE) continue;
                    ChatItem it = (ChatItem) checkBoxes.get(i).getTag();
                    if (it.lockState == LockState.UNLOCKED) selectedIds.add(it.id);
                }
            }
            for (CheckBox cb : checkBoxes) {
                ChatItem it = (ChatItem) cb.getTag();
                cb.setChecked(selectedIds.contains(it.id));
            }
            updateCounters.run();
        });

        cancelModeBtn.setOnClickListener(v -> dialog.dismiss());

        archiveBtn.setOnClickListener(v -> {
            List<ChatItem> targets = collectTargets(items, selectedIds);
            if (targets.isEmpty()) return;
            dialog.dismiss();
            executeSequential(activity, targets, false);
        });

        deleteBtn.setOnClickListener(v -> {
            List<ChatItem> targets = collectTargets(items, selectedIds);
            if (targets.isEmpty()) return;
            showDeleteConfirmation(activity, theme, targets, () -> {
                dialog.dismiss();
                executeSequential(activity, targets, true);
            });
        });

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s == null ? "" : s.toString().trim().toLowerCase();
                for (int i = 0; i < checkBoxes.size(); i++) {
                    ChatItem it = (ChatItem) checkBoxes.get(i).getTag();
                    boolean match = q.isEmpty() || it.title.toLowerCase().contains(q);
                    rowViews.get(i).setVisibility(match ? View.VISIBLE : View.GONE);
                }
                updateCounters.run();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        dialog.show();
    }

    private static void showDeleteConfirmation(Activity activity, Theme theme, List<ChatItem> targets, Runnable onConfirm) {
        int pad = dp(activity, 20);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.background);
        bg.setCornerRadius(dp(activity, 20));
        bg.setStroke(dp(activity, 1), theme.border);
        box.setBackground(bg);

        TextView title = new TextView(activity);
        title.setText(I18n.f("Delete %1$d conversations?", targets.size()));
        title.setTextColor(theme.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        box.addView(title);

        TextView msg = new TextView(activity);
        msg.setText(I18n.tr("This action permanently deletes the selected conversations."));
        msg.setTextColor(theme.inkMuted);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        msg.setPadding(0, dp(activity, 10), 0, dp(activity, 18));
        box.addView(msg);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button cancelBtn = styledButton(activity, I18n.tr("Cancel"), theme.panel, theme.ink);
        Button deleteBtn = styledButton(activity, I18n.tr("Delete"), 0xFFB91C1C, 0xFFFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(activity, 8);
        buttons.addView(cancelBtn, lp);
        buttons.addView(deleteBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(buttons);

        AlertDialog confirm = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(true)
                .create();
        if (confirm.getWindow() != null) {
            confirm.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        cancelBtn.setOnClickListener(v -> confirm.dismiss());
        deleteBtn.setOnClickListener(v -> {
            confirm.dismiss();
            onConfirm.run();
        });
        confirm.show();
    }

    // ---------------------------------------------------------------- Sequential Native Engine

    private static void executeSequential(Activity activity, List<ChatItem> targets, boolean delete) {
        if (!BATCH_RUNNING.compareAndSet(false, true)) {
            Toast.makeText(activity, I18n.tr("A batch operation is already running."), Toast.LENGTH_SHORT).show();
            return;
        }
        Object vm = viewModelRef.get();
        if (vm == null) {
            BATCH_RUNNING.set(false);
            Toast.makeText(activity, I18n.tr("Sidebar controller unavailable. Reopen the sidebar and try again."), Toast.LENGTH_LONG).show();
            return;
        }

        Theme theme = Theme.resolve(activity);
        AtomicBoolean cancelled = new AtomicBoolean(false);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.background);
        bg.setCornerRadius(dp(activity, 18));
        box.setBackground(bg);

        TextView progressText = new TextView(activity);
        progressText.setTextColor(theme.ink);
        progressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        progressText.setText(I18n.f(delete ? "Deleting %1$d of %2$d" : "Archiving %1$d of %2$d", 0, targets.size()));
        box.addView(progressText);

        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(targets.size());
        bar.setProgress(0);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.topMargin = dp(activity, 12);
        barLp.bottomMargin = dp(activity, 12);
        box.addView(bar, barLp);

        Button cancelBtn = styledButton(activity, I18n.tr("Cancel"), theme.panel, theme.ink);
        box.addView(cancelBtn);

        AlertDialog progressDialog = new AlertDialog.Builder(activity)
                .setView(box)
                .setCancelable(false)
                .create();
        if (progressDialog.getWindow() != null) {
            progressDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        cancelBtn.setOnClickListener(v -> cancelled.set(true));
        progressDialog.show();

        final int startVmId = activeVmIdentity;
        new Thread(() -> {
            int succeeded = 0;
            int indeterminateCount = 0;
            int cancelledCount = 0;
            List<ChatItem> failed = new ArrayList<>();
            try {
                int total = targets.size();
                for (int i = 0; i < total; i++) {
                    if (cancelled.get() || activeVmIdentity != startVmId) {
                        cancelledCount = total - i;
                        break;
                    }
                    ChatItem item = targets.get(i);
                    if (resolveLockState(item.rawItem) != LockState.UNLOCKED) {
                        failed.add(item);
                        continue;
                    }
                    final int step = i + 1;
                    MAIN.post(() -> {
                        progressText.setText(I18n.f(delete ? "Deleting %1$d of %2$d" : "Archiving %1$d of %2$d", step, total));
                        bar.setProgress(step);
                    });

                    OpOutcome outcome = invokeNativeOperation(vm, item, delete);
                    if (outcome == OpOutcome.SUCCESS) {
                        succeeded++;
                        synchronized (OBSERVED_ITEMS) {
                            OBSERVED_ITEMS.remove(item.id);
                        }
                    } else if (outcome == OpOutcome.INDETERMINATE) {
                        indeterminateCount++;
                        cancelledCount = total - i - 1;
                        break;
                    } else {
                        failed.add(item);
                    }
                }
            } finally {
                BATCH_RUNNING.set(false);
            }

            refreshSidebar(vm);
            final int okCount = succeeded;
            final int failCount = failed.size();
            final int cancelCount = cancelledCount;
            final int indetCount = indeterminateCount;
            final Set<String> failedIds = new LinkedHashSet<>();
            for (ChatItem f : failed) failedIds.add(f.id);
            MAIN.post(() -> {
                if (progressDialog.isShowing()) progressDialog.dismiss();
                StringBuilder sb = new StringBuilder(I18n.f("Completed: %1$d processed", okCount));
                if (failCount > 0) sb.append(", ").append(I18n.f("%1$d failed", failCount));
                if (cancelCount > 0) sb.append(", ").append(I18n.f("%1$d cancelled", cancelCount));
                if (indetCount > 0) sb.append(", ").append(I18n.f("%1$d indeterminate", indetCount));
                sb.append(".");
                Toast.makeText(activity, sb.toString(), Toast.LENGTH_LONG).show();
                if (!failedIds.isEmpty()) {
                    showMultiSelectDialog(activity, null, failedIds);
                }
            });
        }, "LokiBulkChatOps").start();
    }

    private static OpOutcome invokeNativeOperation(Object vm, ChatItem item, boolean delete) {
        try {
            ClassLoader loader = vm.getClass().getClassLoader();
            Class<?> sjd0Class = item.rawItem.getClass();
            Class<?> intentBase = Class.forName("l2h0", true, loader);
            Class<?> intentClass = Class.forName(delete ? "f7v" : "e7v", true, loader);
            Constructor<?> ctor = intentClass.getDeclaredConstructor(sjd0Class, boolean.class);
            ctor.setAccessible(true);
            Object intent = ctor.newInstance(item.rawItem, false);

            Method processIntent = vm.getClass().getMethod("G", intentBase);
            AtomicReference<Throwable> dispatchError = new AtomicReference<>();
            CountDownLatch dispatched = new CountDownLatch(1);
            MAIN.post(() -> {
                try {
                    processIntent.invoke(vm, intent);
                } catch (Throwable t) {
                    dispatchError.set(t);
                } finally {
                    dispatched.countDown();
                }
            });
            if (!dispatched.await(5, TimeUnit.SECONDS)) {
                return OpOutcome.INDETERMINATE;
            }
            if (dispatchError.get() != null) {
                logError("BulkChatDelete dispatch", dispatchError.get());
                return OpOutcome.FAILED;
            }

            long deadline = System.currentTimeMillis() + 15000L;
            while (System.currentTimeMillis() < deadline) {
                SidebarState state = isStillInSidebarState(vm, item.id);
                if (state == SidebarState.ABSENT) return OpOutcome.SUCCESS;
                if (state == SidebarState.UNKNOWN) return OpOutcome.INDETERMINATE;
                Thread.sleep(150L);
            }
            return OpOutcome.INDETERMINATE;
        } catch (Throwable t) {
            logError("BulkChatDelete invokeNativeOperation", t);
            return OpOutcome.FAILED;
        }
    }

    private static SidebarState isStillInSidebarState(Object vm, String id) {
        try {
            Field stateFlowField = vm.getClass().getSuperclass().getDeclaredField("c");
            stateFlowField.setAccessible(true);
            Object stateFlow = stateFlowField.get(vm);
            if (stateFlow == null) return SidebarState.UNKNOWN;
            Object state = stateFlow.getClass().getMethod("getValue").invoke(stateFlow);
            if (state == null) return SidebarState.UNKNOWN;
            Field listField = state.getClass().getDeclaredField("i");
            listField.setAccessible(true);
            Object listObj = listField.get(state);
            if (!(listObj instanceof List<?>)) return SidebarState.UNKNOWN;
            for (Object entry : (List<?>) listObj) {
                if (entry == null) continue;
                String entryId = readString(entry.getClass(), entry, "a");
                if (id.equals(entryId)) return SidebarState.PRESENT;
            }
            return SidebarState.ABSENT;
        } catch (Throwable ignored) {
            return SidebarState.UNKNOWN;
        }
    }

    private static void refreshSidebar(Object vm) {
        try {
            Method refresh = vm.getClass().getDeclaredMethod("T");
            refresh.setAccessible(true);
            refresh.invoke(vm);
        } catch (Throwable t) {
            logError("BulkChatDelete refreshSidebar", t);
        }
    }

    // ---------------------------------------------------------------- Helpers

    private static List<ChatItem> snapshotItems() {
        synchronized (OBSERVED_ITEMS) {
            return new ArrayList<>(OBSERVED_ITEMS.values());
        }
    }

    private static List<ChatItem> collectTargets(List<ChatItem> items, Set<String> selectedIds) {
        List<ChatItem> out = new ArrayList<>();
        for (ChatItem item : items) {
            if (item.lockState == LockState.UNLOCKED && selectedIds.contains(item.id)) {
                out.add(item);
            }
        }
        return out;
    }

    private static Method findMenuBuilderMethod(ClassLoader loader, Object builder) throws Exception {
        for (Method m : Class.forName("cgn1", true, loader).getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if ("m".equals(m.getName()) && p.length == 12 && p[0].isInstance(builder) && p[1] == int.class) {
                return m;
            }
        }
        return null;
    }

    private static Object menuIcon(ClassLoader loader) throws Exception {
        if (menuIconCache != null) return menuIconCache;
        final Object icon = ChatGPTExtras.icon(loader, "drawable:ds_square_checkmark_regular_24", ICON_FILE);
        Method draw = null;
        Class<?> iconType = Class.forName("k7e0", true, loader);
        for (Method m : Class.forName("gah0", true, loader).getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if ("j".equals(m.getName()) && p.length == 7 && p[1] == iconType && p[3] == long.class) {
                draw = m;
                break;
            }
        }
        if (draw == null) return null;
        draw.setAccessible(true);
        final Method paint = draw;
        Field empty = Class.forName("cep0", true, loader).getDeclaredField("a");
        empty.setAccessible(true);
        final Object modifier = empty.get(null);
        Class<?> function3 = Class.forName("kotlin.jvm.functions.Function3", true, loader);
        Object content = Proxy.newProxyInstance(loader, new Class<?>[] {function3}, (proxy, method, args) -> {
            if ("invoke".equals(method.getName())) {
                int flags = (Integer) args[2];
                paint.invoke(null, args[0], icon, modifier, 0L, args[1], 56 | (flags & 14), 6);
                return unit(loader);
            }
            return defaultObjectMethod(proxy, method, args);
        });
        Class<?> holder = Class.forName("kur", true, loader);
        for (Constructor<?> c : holder.getDeclaredConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length == 3 && p[0] == int.class && p[2] == boolean.class) {
                c.setAccessible(true);
                menuIconCache = c.newInstance(0x10B01C5, content, false);
                return menuIconCache;
            }
        }
        return null;
    }

    private static Button styledButton(Context context, String text, int bgColor, int textColor) {
        Button b = new Button(context);
        b.setText(text);
        b.setTextColor(textColor);
        b.setAllCaps(false);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bgColor);
        d.setCornerRadius(dp(context, 12));
        b.setBackground(d);
        return b;
    }

    private static int dp(Context context, int dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics()));
    }

    private static String readString(Class<?> cls, Object obj, String fieldName) {
        Object v = readField(cls, obj, fieldName);
        return v instanceof String ? (String) v : null;
    }

    private static boolean readBoolean(Class<?> cls, Object obj, String fieldName) {
        try {
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.getBoolean(obj);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static Object readField(Class<?> cls, Object obj, String fieldName) {
        try {
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            return f.get(obj);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void logError(String msg, Throwable t) {
        LokiLog.error(ChatGPTExport.currentActivity(), msg, t);
    }

    private static Object unit(ClassLoader loader) {
        try {
            Field f = Class.forName("jbe1", true, loader).getDeclaredField("a");
            f.setAccessible(true);
            return f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object defaultObjectMethod(Object proxy, Method method, Object[] args) {
        switch (method.getName()) {
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == (args != null && args.length > 0 ? args[0] : null);
            case "toString": return "LokiBulkChatDelete";
            default: return null;
        }
    }

    private static final class Theme {
        final int background;
        final int surface;
        final int panel;
        final int border;
        final int ink;
        final int inkMuted;
        final int accent;

        Theme(int background, int surface, int panel, int border, int ink, int inkMuted, int accent) {
            this.background = background;
            this.surface = surface;
            this.panel = panel;
            this.border = border;
            this.ink = ink;
            this.inkMuted = inkMuted;
            this.accent = accent;
        }

        static Theme resolve(Context context) {
            int nightMask = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            boolean dark = nightMask == Configuration.UI_MODE_NIGHT_YES;
            boolean customTheme = hasMetaFlag(context, "app.loki.menu.customtheme");
            int accent = MaterialYou.settingsAccent(dark, dark ? 0xFF38BDF8 : 0xFF10A37F);
            if (!dark) {
                return new Theme(0xFFFFFFFF, 0xFFF3F3F3, 0xFFE8E8E8, 0xFFD4D4D4, 0xFF0D0D0D, 0xFF5D5D5D, accent);
            }
            if (customTheme) {
                return new Theme(0xFF000000, ChatGPTPalettes.color(0xFF0B1220),
                        ChatGPTPalettes.color(0xFF111E30), ChatGPTPalettes.color(0xFF20334D),
                        0xFFE8E8E8, 0xFF94A3B8, accent);
            }
            return new Theme(0xFF212121, 0xFF303030, 0xFF3A3A3A, 0xFF414141, 0xFFECECEC, 0xFFAFAFAF, accent);
        }

        private static boolean hasMetaFlag(Context context, String key) {
            try {
                ApplicationInfo ai = context.getPackageManager().getApplicationInfo(
                        context.getPackageName(), PackageManager.GET_META_DATA);
                Bundle meta = ai.metaData;
                return meta != null && meta.getBoolean(key, false);
            } catch (Throwable ignored) {
                return false;
            }
        }
    }
}
