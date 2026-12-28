/*
 * SoftUi - Android UI component library
 * Copyright (C)2026 wisely-leo
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.wiselyleo.softui;
import android.annotation.SuppressLint;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import static io.github.wiselyleo.softui.SoftUi.*;
/**
 * 对话框 / 面板体系（infoDialog / confirm / 单选多选 / 日期时间 / 数字滚轮 / PanelBuilder 面板）的实现。
 * 拆分自 SoftUi 门面类：对外 API 仍是 {@link SoftUi} 的同名转发方法，
 * 标记常量（TAG_DIALOG_*）与回调接口（ConfirmCb 等）保持在 SoftUi 中。
 */
final class SoftUiDialogs {
    private SoftUiDialogs() {}
    /** 弹窗面板入场动画 / 退出中标记（用于可打断）。 */
    private static final int PANEL_ENTER_TAG = "softui_panel_enter".hashCode();
    private static final int PANEL_DISMISS_TAG = "softui_panel_dismiss".hashCode();
    /** 当前仍挂在窗口上的 SoftUi 面板（用于返回键优先关闭最上层面板）。 */
    private static final java.util.ArrayList<PanelHandleImpl> ACTIVE_PANELS =
            new java.util.ArrayList<>();

    private static boolean hasDialogButtons(View v) {
        if (v == null) return false;
        try { if (v.getTag(TAG_DIALOG_BUTTON) != null) return true; } catch (Throwable ignored) {}
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (hasDialogButtons(g.getChildAt(i))) return true;
            }
        }
        return false;
    }

    public static void colorPickerDialog(final View anchor, String title, int initialRgb,
                                         final ColorInputCb cb) {
        showPanel(anchor, title, 16f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                LinearLayout line = hRow(ctx);
                final View preview = new View(ctx);
                final android.graphics.drawable.GradientDrawable pv =
                        roundRect(0xFF000000 | (initialRgb & 0xFFFFFF), 12f, INPUT_STROKE, 1f, ctx);
                preview.setBackground(pv);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(ctx, 48f), dp(ctx, 48f));
                plp.rightMargin = dp(ctx, 12f);
                line.addView(preview, plp);

                final android.widget.EditText et = buildInput(ctx, BODY_SIZE + 4f);
                et.setText(String.format("%06X", initialRgb & 0xFFFFFF));
                et.setGravity(Gravity.CENTER);
                et.setHint("RRGGBB");
                et.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                        | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
                et.setFilters(new android.text.InputFilter[]{
                        new android.text.InputFilter.LengthFilter(7),
                        new android.text.InputFilter() {
                            @Override public CharSequence filter(CharSequence src, int st, int en,
                                                                 android.text.Spanned dst, int dstart, int dend) {
                                StringBuilder sb = new StringBuilder();
                                for (int i2 = st; i2 < en; i2++) {
                                    char ch = Character.toUpperCase(src.charAt(i2));
                                    if ((ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'F') || ch == '#') sb.append(ch);
                                }
                                return sb.toString();
                            }
                        }
                });
                line.addView(et, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                LinearLayout.LayoutParams lnlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lnlp.bottomMargin = dp(ctx, 12f);
                inner.addView(line, lnlp);

                final int[] result = { initialRgb & 0xFFFFFF, 0 };
                final java.util.function.Consumer<String> eval = raw0 -> {
                    String raw = raw0.trim();
                    if (raw.startsWith("#")) raw = raw.substring(1);
                    if (raw.length() == 6) {
                        try {
                            int rgb = (int) Long.parseLong(raw, 16) & 0xFFFFFF;
                            result[0] = rgb; result[1] = 1;
                            pv.setColor(0xFF000000 | rgb);
                            preview.setBackground(pv);
                            return;
                        } catch (Throwable ignored) {}
                    }
                    result[1] = 0;
                    pv.setColor(0xFF9E9E9E);
                    preview.setBackground(pv);
                };
                et.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s2, int a, int b, int c2) {}
                    @Override public void onTextChanged(CharSequence s2, int a, int b, int c2) {}
                    @Override public void afterTextChanged(android.text.Editable s2) { eval.accept(s2.toString()); }
                });

                addDialogButtons(ctx, inner, sDialogCancelLabel, sDialogOkLabel, dismiss, null, () -> {
                    try { eval.accept(et.getText().toString()); } catch (Throwable ignored) {}
                    if (result[1] == 1 && cb != null) cb.onColor(result[0], true);
                });
                et.postDelayed(new Runnable() {
                    @Override public void run() {
                        try {
                            et.requestFocus();
                            et.setSelection(et.getText().length());
                            android.view.inputmethod.InputMethodManager imm =
                                    (android.view.inputmethod.InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                            if (imm != null) imm.showSoftInput(et, 0); // 0 = SHOW_IMPLICIT（已废弃常量）
                        } catch (Throwable ignored) {}
                    }
                }, 260);
            }
        });
    }

    public static PanelHandle infoDialog(View anchor, String title, String message, String closeText) {
        final String msg = message;
        final String closeLabel = (closeText == null ? sDialogCloseLabel : closeText);
        return showPanel(anchor, title, 12f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                addDialogMessage(ctx, inner, msg, Gravity.START);

                addDialogButtons(ctx, inner, closeLabel, null, dismiss, null, null);
            }
        });
    }
    /** 信息对话框（带副标题与可选主操作按钮）：长文本走官方滚动消息区，关闭按钮官方渲染。 */
    public static PanelHandle infoDialog(View anchor, String title, String subtitle, String message,
                                         String closeText, String actionText,
                                         final Runnable onAction) {
        final String msg = message;
        final String sub = subtitle;
        final String actLabel = actionText;
        final String closeLabel = (closeText == null ? sDialogCloseLabel : closeText);
        final boolean hasSub = sub != null && sub.length() > 0;
        final boolean hasAction = actLabel != null && actLabel.length() > 0;
        return showPanel(anchor, title, hasSub ? 6f : 12f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                if (hasSub) {
                    TextView tvSub = text(ctx, sub, SUB_SIZE, TEXT_SECONDARY);
                    tvSub.setGravity(Gravity.CENTER);
                    tvSub.setLineSpacing(dp(ctx, 3f), 1f);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    slp.bottomMargin = dp(ctx, 12f);
                    inner.addView(tvSub, slp);
                }
                addDialogMessage(ctx, inner, msg, Gravity.START);
                if (hasAction) {
                    addDialogButtons(ctx, inner, closeLabel, actLabel, dismiss, null, onAction);
                } else {
                    addDialogButtons(ctx, inner, closeLabel, null, dismiss, null, null);
                }
            }
        });
    }
    /**
     * 信息对话框（自定义内容）：标题 + 副标题 + 任意内容视图（官方滚动区，自动裁剪 / 限高）
     * + 关闭按钮与可选主操作按钮。
     */
    public static PanelHandle infoDialog(View anchor, String title, String subtitle,
                                         View content, String closeText,
                                         String actionText, final Runnable onAction) {
        return infoDialog(anchor, title, subtitle, content, closeText, actionText, 0, onAction);
    }
    /**
     * 同 {@link #infoDialog(View, String, String, View, String, String, Runnable)}，
     * actionColor 非 0 时主操作按钮改用「浅色填充 + 该色文字」样式（例如 {@link #DESTRUCTIVE}）。
     */
    public static PanelHandle infoDialog(View anchor, String title, String subtitle,
                                         final View content, String closeText,
                                         String actionText, final int actionColor,
                                         final Runnable onAction) {
        final String sub = subtitle;
        final String actLabel = actionText;
        final String closeLabel = (closeText == null ? sDialogCloseLabel : closeText);
        final boolean hasSub = sub != null && sub.length() > 0;
        final boolean hasAction = actLabel != null && actLabel.length() > 0;
        return showPanel(anchor, title, hasSub ? 6f : 12f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                if (hasSub) {
                    TextView tvSub = text(ctx, sub, SUB_SIZE, TEXT_SECONDARY);
                    tvSub.setGravity(Gravity.CENTER);
                    tvSub.setLineSpacing(dp(ctx, 3f), 1f);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    slp.bottomMargin = dp(ctx, 12f);
                    inner.addView(tvSub, slp);
                }
                addDialogContent(ctx, inner, content);
                if (hasAction) {
                    addDialogButtons(ctx, inner, closeLabel, actLabel, dismiss, null, onAction,
                            actionColor);
                } else {
                    addDialogButtons(ctx, inner, closeLabel, null, dismiss, null, null);
                }
            }
        });
    }
    /** Markdown 对话框：渲染 Markdown 后走官方自定义内容对话框（滚动区自动裁剪 / 限高）。 */
    public static PanelHandle markdownDialog(View anchor, String title, String subtitle,
                                             String markdown, String closeText,
                                             String actionText, int actionColor,
                                             final Runnable onAction) {
        if (anchor == null) return null;
        View content = SoftUiMarkdown.render(anchor.getContext(), markdown);
        try { content.setTag(SoftUi.TAG_DIALOG_MESSAGE, Boolean.TRUE); }
        catch (Throwable ignored) {}
        return infoDialog(anchor, title, subtitle, content, closeText, actionText,
                actionColor, onAction);
    }
    public static PanelHandle confirm(View anchor, String title, String message,
                                      String okText, String cancelText,
                                      final ConfirmCb onConfirm) {
        return confirm(anchor, title, message, okText, cancelText, onConfirm, null);
    }
    public static PanelHandle confirm(View anchor, String title, String message,
                                      String okText, String cancelText,
                                      final ConfirmCb onConfirm, final ConfirmCb onCancel) {
        final String msg = message;
        final String cancelLabel = (cancelText == null ? sDialogCancelLabel : cancelText);
        final String okLabel = (okText == null ? sDialogOkLabel : okText);
        return showPanel(anchor, title, 12f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                addDialogMessage(ctx, inner, msg, Gravity.CENTER);
                addDialogButtons(ctx, inner, cancelLabel, okLabel, dismiss,
                        onCancel == null ? null : () -> {
                            try { onCancel.onConfirm(); } catch (Throwable ignored) {}
                        },
                        onConfirm == null ? null : () -> {
                            try { onConfirm.onConfirm(); } catch (Throwable ignored) {}
                        });
            }
        });
    }

    private static void setCheckMark(TextView mark, boolean on) {
        final String s = on ? "✓" : "";
        mark.setText(s);
    }
    /**
     * 对话框列表行按压反馈：只做左右铺满到面板边缘（与面板左右对齐），上下不越出行的范围。
     * 面板内容有内边距（标题 / 按钮 / 底部留白）时，行并不贴着面板圆角，
     * 之前按首末行向上/下扩展并加圆角会画出「悬空的圆角灰条」（还盖住底部留白），所以这里不做上下扩展与圆角。
     */
    private static void applyDialogRowsPressGroup(final LinearLayout inner,
                                                   final java.util.List<View> rows) {
        if (inner != null) {
            inner.setClipChildren(false);
            inner.setClipToPadding(false);
        }
        final int n = rows.size();
        for (int i = 0; i < n; i++) {
            View r = rows.get(i);
            if (isPressable(r)) applyPressFeedback(r, false, false, null);
        }
    }
    /** 单选列表项禁用态的不透明度。 */
    private static final float CHOICE_DISABLED_ALPHA = 0.38f;
    /** 单选列表对话框：点击一项即回传下标并关闭。 */
    public static void singleChoiceDialog(final View anchor, String title,
                                          final String[] items, final int checked,
                                          final IntCb onPick) {
        if (items == null || items.length == 0) return;
        ChoiceOption[] options = new ChoiceOption[items.length];
        for (int i = 0; i < items.length; i++) {
            options[i] = new ChoiceOption(items[i], null, true);
        }
        singleChoiceDialog(anchor, title, null, options, checked, onPick);
    }
    /**
     * 单选面板：点击一项即回传下标并关闭；支持面板副标题、逐项副标题与禁用态。
     * 禁用项（{@code enabled=false}）置灰并忽略点击，选中下标仍由 {@code checked} 决定。
     */
    public static void singleChoiceDialog(final View anchor, String title,
                                          final String subtitle,
                                          final ChoiceOption[] options, final int checked,
                                          final IntCb onPick) {
        if (options == null || options.length == 0) return;
        showPanel(anchor, title, 10f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                if (subtitle != null && subtitle.length() > 0) {
                    TextView sub = text(ctx, subtitle, SUB_SIZE, TEXT_SECONDARY);
                    sub.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    slp.bottomMargin = dp(ctx, 10f);
                    inner.addView(sub, slp);
                }
                final java.util.ArrayList<View> rows = new java.util.ArrayList<>();
                for (int i = 0; i < options.length; i++) {
                    final int idx = i;
                    final ChoiceOption option = options[i];
                    final TextView mark = text(ctx, "", BODY_SIZE + 2f, ACCENT);
                    setCheckMark(mark, idx == checked);
                    Row row = new Row(ctx, option.title == null ? "" : option.title, mark, false);
                    if (option.subtitle != null && option.subtitle.length() > 0) {
                        row.subtitle(option.subtitle);
                    }
                    if (option.enabled) {
                        markPressable(row);
                        row.setOnClickListener(v -> {
                            dismiss.run();
                            if (onPick != null) {
                                try { onPick.run(idx); } catch (Throwable ignored) {}
                            }
                        });
                        rows.add(row);
                    } else {
                        row.setAlpha(CHOICE_DISABLED_ALPHA);
                    }
                    inner.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                applyDialogRowsPressGroup(inner, rows);
            }
        });
    }

    /** 多选列表对话框：点“确定”后回传选中状态数组。 */
    public static void multiChoiceDialog(final View anchor, String title,
                                         final String[] items, final boolean[] checked,
                                         final MultiCb onResult) {
        if (items == null || items.length == 0) return;
        final boolean[] sel = new boolean[items.length];
        if (checked != null) {
            System.arraycopy(checked, 0, sel, 0, Math.min(checked.length, items.length));
        }
        showPanel(anchor, title, 10f, new PanelBuilder() {
            @Override public void build(ViewGroup host, final Context ctx,
                                        final LinearLayout inner, android.widget.FrameLayout panel,
                                        final Runnable dismiss) {
                final java.util.ArrayList<View> rows = new java.util.ArrayList<>();
                for (int i = 0; i < items.length; i++) {
                    final int idx = i;
                    final TextView mark = text(ctx, "", BODY_SIZE + 2f, ACCENT);
                    setCheckMark(mark, sel[idx]);
                    Row row = new Row(ctx, items[i] == null ? "" : items[i], mark, false);
                    markPressable(row);
                    row.setOnClickListener(v -> {
                        sel[idx] = !sel[idx];
                        setCheckMark(mark, sel[idx]);
                    });
                    inner.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    rows.add(row);
                }
                applyDialogRowsPressGroup(inner, rows);
                addDialogButtons(ctx, inner, sDialogCancelLabel, sDialogOkLabel, dismiss,
                        null,
                        () -> {
                            if (onResult != null) {
                                try { onResult.onResult(sel); } catch (Throwable ignored) {}
                            }
                        });
            }
        });
    }

    /** 日期选择对话框（系统 DatePickerDialog，按当前 SoftUi 深浅色选择主题）。 */
    public static void datePickerDialog(Context c, int year, int month, int day,
                                        final DateCb cb) {
        if (c == null) return;
        try {
            int theme = DARK ? android.R.style.Theme_Material_Dialog_Alert
                             : android.R.style.Theme_Material_Light_Dialog_Alert;
            android.app.DatePickerDialog d = new android.app.DatePickerDialog(c, theme,
                    (view, y, m, d2) -> { if (cb != null) cb.onDate(y, m + 1, d2); },
                    year, Math.max(0, Math.min(11, month - 1)),
                    Math.max(1, Math.min(31, day)));
            d.show();
        } catch (Throwable t) {
            reportError("SoftUi", "datePickerDialog failed", t);
        }
    }
    /** 时间选择对话框（系统 TimePickerDialog）。 */
    public static void timePickerDialog(Context c, int hour, int minute, boolean is24Hour,
                                        final TimeCb cb) {
        if (c == null) return;
        try {
            int theme = DARK ? android.R.style.Theme_Material_Dialog_Alert
                             : android.R.style.Theme_Material_Light_Dialog_Alert;
            android.app.TimePickerDialog d = new android.app.TimePickerDialog(c, theme,
                    (view, h, m) -> { if (cb != null) cb.onTime(h, m); },
                    Math.max(0, hour), Math.max(0, minute), is24Hour);
            d.show();
        } catch (Throwable t) {
            reportError("SoftUi", "timePickerDialog failed", t);
        }
    }
    /** 滚轮数字选择器（系统 NumberPicker，值变化时回调）。 */
    public static android.widget.NumberPicker numberPicker(Context c, int min, int max,
                                                           int value, final IntCb cb) {
        // 系统 NumberPicker 的文字 / 分隔线颜色取自 Context 主题，而本库的 Activity 主题恒为浅色，
        // 深色模式下滚轮文字会是一团黑；这里用深色 ContextThemeWrapper 创建它，并显式设置文字色
        Context npc = c;
        if (DARK) {
            try {
                npc = new android.view.ContextThemeWrapper(c, android.R.style.Theme_Material);
            } catch (Throwable ignored) {}
        }
        android.widget.NumberPicker np = new android.widget.NumberPicker(npc);
        if (DARK && android.os.Build.VERSION.SDK_INT >= 29) {
            try { np.setTextColor(TEXT_PRIMARY); } catch (Throwable ignored) {}
        }
        np.setMinValue(min);
        np.setMaxValue(max);
        np.setValue(Math.max(min, Math.min(max, value)));
        np.setWrapSelectorWheel(false);
        np.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (cb != null) {
            np.setOnValueChangedListener((picker, oldVal, newVal) -> cb.run(newVal));
        }
        return np;
    }

    private static final class PanelHandleImpl implements PanelHandle {
        private final View overlayView;
        private final Runnable dismissRunnable;
        private Runnable onDismiss;
        private boolean dismissed;
        private Object backDispatcher;
        private Object backCallback;
        PanelHandleImpl(final View overlayView, final Runnable dismissRunnable, final Context ctx) {
            this.overlayView = overlayView;
            this.dismissRunnable = dismissRunnable;
            ACTIVE_PANELS.add(this);
            attachBack(ctx);
            overlayView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {}
                @Override public void onViewDetachedFromWindow(View v) {
                    v.removeOnAttachStateChangeListener(this);
                    fireDismissed();
                }
            });
        }
        @Override public void dismiss() {
            if (dismissRunnable != null) dismissRunnable.run();
        }
        @Override public boolean isShowing() {
            return overlayView.getParent() != null
                    && !Boolean.TRUE.equals(overlayView.getTag(PANEL_DISMISS_TAG));
        }
        @Override public void setDismissOnScrim(boolean allow) {
            if (allow) {
                overlayView.setOnClickListener(v -> {
                    if (dismissRunnable != null) dismissRunnable.run();
                });
            } else {
                overlayView.setOnClickListener(null);
            }
        }
        @Override public void setOnDismissListener(Runnable listener) {
            onDismiss = listener;
        }
        @Override public View getOverlayView() {
            return overlayView;
        }
        /** API 33+：面板打开期间在宿主 Activity 窗口登记返回回调，返回键先关闭面板。 */
        private void attachBack(Context ctx) {
            if (android.os.Build.VERSION.SDK_INT < 33) return;
            try {
                final android.app.Activity a = findActivity(ctx);
                if (a == null) return;
                android.view.Window win = a.getWindow();
                if (win == null) return;
                final android.window.OnBackInvokedDispatcher d = win.getOnBackInvokedDispatcher();
                if (d == null) return;
                // API 34+ 用 OnBackAnimationCallback：手势开始 / 进度都只交给本面板，
                // 避免宿主页面的预测返回跟手动画插进来和面板「打架」；松手时关闭面板。
                final android.window.OnBackInvokedCallback cb;
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    cb = new android.window.OnBackAnimationCallback() {
                        @Override public void onBackStarted(android.window.BackEvent e) {}
                        @Override public void onBackProgressed(android.window.BackEvent e) {}
                        @Override public void onBackCancelled() {}
                        @Override public void onBackInvoked() {
                            unregisterBack();
                            if (dismissRunnable != null) dismissRunnable.run();
                        }
                    };
                } else {
                    cb = new android.window.OnBackInvokedCallback() {
                        @Override public void onBackInvoked() {
                            unregisterBack();
                            if (dismissRunnable != null) dismissRunnable.run();
                        }
                    };
                }
                d.registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
                backDispatcher = d;
                backCallback = cb;
            } catch (Throwable ignored) {}
        }
        private void unregisterBack() {
            Object cb = backCallback;
            Object d = backDispatcher;
            backCallback = null;
            backDispatcher = null;
            if (cb == null || d == null) return;
            if (android.os.Build.VERSION.SDK_INT < 33) return;
            try {
                ((android.window.OnBackInvokedDispatcher) d)
                        .unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) cb);
            } catch (Throwable ignored) {}
        }
        void fireDismissed() {
            if (dismissed) return;
            dismissed = true;
            unregisterBack();
            ACTIVE_PANELS.remove(this);
            Runnable l = onDismiss;
            if (l != null) {
                try { l.run(); } catch (Throwable ignored) {}
            }
        }
    }
    /** 当前窗口是否存在已打开的 SoftUi 面板。 */
    public static boolean hasOpenPanel() {
        for (int i = ACTIVE_PANELS.size() - 1; i >= 0; i--) {
            if (ACTIVE_PANELS.get(i).isShowing()) return true;
        }
        return false;
    }
    /** 关闭最上层 SoftUi 面板；有关闭返回 true（用于返回键优先关闭面板）。 */
    public static boolean dismissTopPanel() {
        for (int i = ACTIVE_PANELS.size() - 1; i >= 0; i--) {
            PanelHandleImpl p = ACTIVE_PANELS.get(i);
            if (p.isShowing()) {
                p.dismiss();
                return true;
            }
            ACTIVE_PANELS.remove(i);
        }
        return false;
    }

    public static PanelHandle showPanel(final View anchor, String title, float titleBottomMarginDp,
                                 final PanelBuilder builder) {
        try {

            ViewGroup host = null;
            View v0 = anchor;
            while (v0 instanceof View) {
                if (v0 instanceof ViewGroup) host = (ViewGroup) v0;
                android.view.ViewParent pp = v0.getParent();
                if (!(pp instanceof View)) break;
                v0 = (View) pp;
            }
            if (host == null) host = resolveHost(anchor);
            if (host == null) return null;
            final ViewGroup fhost = host;
            final Context ctx = host.getContext();
            final android.widget.ScrollView sample = scrollerOf(host);

            final android.widget.FrameLayout overlay = new android.widget.FrameLayout(ctx);
            overlay.setBackgroundColor(SCRIM);
            overlay.setClickable(true);
            overlay.setFocusable(true);
            final android.widget.FrameLayout panel = new android.widget.FrameLayout(ctx);
            panel.setClickable(true);
            final float corner = 28f;
            panel.setClipToOutline(true);
            panel.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    int w = v.getWidth(), h = v.getHeight();
                    if (w <= 0 || h <= 0) { o.setEmpty(); return; }
                    o.setRoundRect(0, 0, w, h, dp(v.getContext(), corner));
                }
            });
            final Runnable[] adjustPanelHeight = new Runnable[1];
            adjustPanelHeight[0] = () -> {
                try {
                    int w = panel.getWidth();
                    if (w <= 0) w = ctx.getResources().getDisplayMetrics().widthPixels - dp(ctx, 24f);
                    panel.measure(
                            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    int targetH = panel.getMeasuredHeight();

                    int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
                    int maxPanelH = screenH - dp(ctx, 40f) * 2 - navBarH(ctx);
                    if (maxPanelH < dp(ctx, 120f)) maxPanelH = screenH - dp(ctx, 40f) * 2;
                    if (targetH > maxPanelH) targetH = maxPanelH;
                    android.widget.FrameLayout.LayoutParams p2 =
                            (android.widget.FrameLayout.LayoutParams) panel.getLayoutParams();
                    if (p2 != null) {
                        p2.height = targetH;
                        panel.setLayoutParams(p2);
                    }
                } catch (Throwable ignored) {}
            };

            final LinearLayout inner = new LinearLayout(ctx);
            inner.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(ctx, PAD + 6f);
            inner.setPadding(pad, pad, pad, pad);
            inner.setClipChildren(false);
            inner.setClipToPadding(false);
            if (title != null && title.length() > 0) {
                TextView tvT = text(ctx, title, BODY_SIZE + 2f, TEXT_PRIMARY);
                tvT.setTypeface(tvT.getTypeface(), android.graphics.Typeface.BOLD);
                tvT.setGravity(Gravity.CENTER);
                try { tvT.setTag(TAG_DIALOG_TITLE, Boolean.TRUE); } catch (Throwable ignored) {}
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.bottomMargin = dp(ctx, titleBottomMarginDp);
                inner.addView(tvT, tlp);
            }

            final LiveGlass[] glassRef = new LiveGlass[1];
            final PanelHandleImpl[] handleRef = new PanelHandleImpl[1];
            final Runnable dismiss = () -> dismissPanelRaw(fhost, overlay, panel, ctx,
                    glassRef[0], handleRef[0]);
            final PanelHandleImpl handle = new PanelHandleImpl(overlay, dismiss, ctx);
            handleRef[0] = handle;

            if (builder != null) {
                builder.build(fhost, ctx, inner, panel, dismiss);
            }
            // 没有任何「取消 / 确定」按钮的弹窗：点空白处（遮罩）即可关闭
            if (!hasDialogButtons(inner)) {
                overlay.setOnClickListener(v -> dismiss.run());
            }

            panel.addView(inner, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            final android.widget.FrameLayout.LayoutParams plp =
                    new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.gravity = Gravity.BOTTOM;
            plp.leftMargin = dp(ctx, 12f);
            plp.rightMargin = dp(ctx, 12f);
            final int baseBottom = dp(ctx, 40f);
            plp.bottomMargin = baseBottom;
            overlay.addView(panel, plp);

            final int[] curMargin = { baseBottom };
            final android.animation.ValueAnimator[] insetAnim =
                    new android.animation.ValueAnimator[1];
            overlay.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                    int ime = 0;
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        try { ime = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom; } catch (Throwable ignored) {}
                    }
                    final int toMargin = (ime > 0) ? ime + dp(ctx, 12f) : baseBottom;
                    if (toMargin == curMargin[0]) return insets;
                    curMargin[0] = toMargin;
                    if (insetAnim[0] != null) insetAnim[0].cancel();
                    android.animation.ValueAnimator va =
                            android.animation.ValueAnimator.ofInt(plp.bottomMargin, toMargin);
                    insetAnim[0] = va;
                    va.setDuration(200);
                    va.setInterpolator(new android.view.animation.DecelerateInterpolator());
                    va.addUpdateListener(a -> {
                        plp.bottomMargin = (Integer) a.getAnimatedValue();
                        panel.setLayoutParams(plp);
                        LiveGlass g = glassRef[0];
                        if (g != null) g.doTick();
                    });
                    va.start();
                    return insets;
                }
            });

            panel.post(new Runnable() {
                @Override public void run() {
                    adjustPanelHeight[0].run();
                    if (sample != null) {
                        try {
                            LiveGlass g = new LiveGlass(ctx, sample, BLUR_RADIUS, GLASS_TINT, corner);
                            g.setClickable(false);
                            glassRef[0] = g;
                            panel.addView(g, 0, new android.widget.FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                            g.start();
                        } catch (Throwable t2) {
                            reportError("SoftUi", "showPanel glass failed", t2);
                            panel.setBackground(roundRect(CARD_FILL, corner, ctx));
                        }
                    } else {
                        panel.setBackground(roundRect(DIALOG_FILL, corner, ctx));
                    }
                }
            });

            overlay.requestApplyInsets();
            fhost.addView(overlay, new android.view.ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            overlay.setAlpha(0f);
            overlay.animate().alpha(1f).setDuration(180).start();
            panel.setTranslationY(dp(ctx, 80f));
            final android.animation.ValueAnimator enter =
                    android.animation.ValueAnimator.ofFloat(dp(ctx, 80f), 0f);
            enter.setDuration(240);
            enter.setInterpolator(new android.view.animation.DecelerateInterpolator());
            enter.addUpdateListener(a -> {
                panel.setTranslationY((Float) a.getAnimatedValue());
                LiveGlass g = glassRef[0];
                if (g != null) g.doTick();
            });
            enter.start();
            panel.setTag(PANEL_ENTER_TAG, enter);
            return handle;
        } catch (Throwable t) {
            reportError("SoftUi", "showPanel failed", t);
            return null;
        }
    }

    private static void dismissPanelRaw(final ViewGroup host, final View overlayView,
                                        final View panelView, final Context ctx,
                                        final LiveGlass glass, final PanelHandleImpl handle) {
        try {
            if (overlayView.getParent() == null) return;
            if (Boolean.TRUE.equals(overlayView.getTag(PANEL_DISMISS_TAG))) return;
            overlayView.setTag(PANEL_DISMISS_TAG, Boolean.TRUE);
            // 可打断：取消仍在进行的入场动画，从当前位置继续滑出 / 淡出
            Object enterTag = panelView.getTag(PANEL_ENTER_TAG);
            if (enterTag instanceof android.animation.ValueAnimator) {
                ((android.animation.ValueAnimator) enterTag).cancel();
                panelView.setTag(PANEL_ENTER_TAG, null);
            }
            panelView.animate().translationY(dp(ctx, 80f)).setDuration(200)
                    .setInterpolator(new android.view.animation.AccelerateInterpolator())
                    .setUpdateListener(a -> { if (glass != null) glass.doTick(); })
                    .start();
            overlayView.animate().alpha(0f).setDuration(200)
                    .setListener(new android.animation.AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(android.animation.Animator a) {
                            try { host.removeView(overlayView); } catch (Throwable ignored) {}
                            if (handle != null) handle.fireDismissed();
                        }
                    }).start();
        } catch (Throwable ignored) {}
    }

    @SuppressLint("ClickableViewAccessibility") // onTouch 只负责按压态（返回 false，点击仍由 View 处理）
    private static TextView dialogButton(Context c, String label, int color,
                                         boolean filled, boolean stretch) {
        TextView t = text(c, label, BODY_SIZE, filled ? 0xFFFFFFFF : color);
        t.setGravity(Gravity.CENTER);
        try { t.setTag(TAG_DIALOG_BUTTON, Boolean.TRUE); } catch (Throwable ignored) {}
        final float radius = dp(c, 24f);
        int ph = stretch ? dp(c, 8f) : dp(c, 22f), pv = dp(c, 10f);
        t.setPadding(ph, pv, ph, pv);
        final int baseColor = filled ? ACCENT : BTN_SUBTLE;
        final int pressColor = filled ? darken(ACCENT, 0.85f) : BTN_SUBTLE_PRESS;
        final android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        bg.setCornerRadius(radius);
        bg.setColor(baseColor);
        t.setBackground(bg);
        t.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    bg.setColor(pressColor);
                    v.invalidate();
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    bg.setColor(baseColor);
                    v.invalidate();
                    break;
            }
            return false;
        });
        return t;
    }

    private static void addDialogMessage(final Context ctx, final LinearLayout inner,
                                         final String msg, final int gravity) {
        if (msg == null || msg.length() == 0) return;
        TextView tvM = text(ctx, msg, SUB_SIZE + 2f, TEXT_SECONDARY);
        tvM.setGravity(gravity);
        tvM.setLineSpacing(dp(ctx, 5f), 1f);
        try { tvM.setTag(TAG_DIALOG_MESSAGE, Boolean.TRUE); } catch (Throwable ignored) {}
        addDialogContent(ctx, inner, tvM);
    }
    /**
     * 对话框自定义内容区：把内容视图放进官方滚动容器（自动裁剪视口并限高）。
     * 对话框的 inner 为了按压反馈能左右铺满设置了 clipChildren=false，
     * 这会让 ScrollView 的滚动内容也不再被裁剪（滚出视口的部分会画到标题 / 按钮上）。
     * 这里用一个默认裁剪的 FrameLayout 把 ScrollView 包住，把滚动视口重新裁掉。
     */
    private static void addDialogContent(final Context ctx, final LinearLayout inner,
                                         final View content) {
        if (content == null) return;
        final android.widget.ScrollView msgScroll = new android.widget.ScrollView(ctx);
        msgScroll.setVerticalFadingEdgeEnabled(true);
        msgScroll.setFadingEdgeLength(dp(ctx, 20f));
        msgScroll.setVerticalScrollBarEnabled(false);
        msgScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        msgScroll.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        final android.widget.FrameLayout msgClip = new android.widget.FrameLayout(ctx);
        msgClip.setClipChildren(true);
        msgClip.setClipToPadding(true);
        msgClip.addView(msgScroll, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.bottomMargin = dp(ctx, 16f);
        inner.addView(msgClip, mlp);
        try {
            int panelW = ctx.getResources().getDisplayMetrics().widthPixels - dp(ctx, 24f);
            int contentW = panelW - dp(ctx, (PAD + 6f) * 2f);
            content.measure(
                    View.MeasureSpec.makeMeasureSpec(contentW, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int maxMsgH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.55f);
            int th = content.getMeasuredHeight();
            if (th > maxMsgH) {
                mlp.height = maxMsgH;
                msgClip.setLayoutParams(mlp);
            }
        } catch (Throwable ignored) {}
    }

    private static void addDialogButtons(final Context ctx, final LinearLayout inner,
                                         final String cancelLabel, final String okLabel,
                                         final Runnable dismiss,
                                         final Runnable onCancel, final Runnable onOk) {
        addDialogButtons(ctx, inner, cancelLabel, okLabel, dismiss, onCancel, onOk, 0);
    }
    private static void addDialogButtons(final Context ctx, final LinearLayout inner,
                                         final String cancelLabel, final String okLabel,
                                         final Runnable dismiss,
                                         final Runnable onCancel, final Runnable onOk,
                                         final int okColor) {
        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.BOTTOM);
        if (okLabel == null) {
            TextView btnClose = dialogButton(ctx, cancelLabel, ACCENT, true, true);
            try { btnClose.setTag(TAG_DIALOG_CLOSE, Boolean.TRUE); } catch (Throwable ignored) {}
            btnClose.setOnClickListener(v -> {
                dismiss.run();
                if (onOk != null) {
                    try { onOk.run(); } catch (Throwable ignored) {}
                }
            });
            btnRow.addView(btnClose, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 46f)));
        } else {
            TextView btnCancel = dialogButton(ctx, cancelLabel, TEXT_SECONDARY, false, true);
            try { btnCancel.setTag(TAG_DIALOG_CANCEL, Boolean.TRUE); } catch (Throwable ignored) {}
            btnCancel.setOnClickListener(v -> {
                dismiss.run();
                if (onCancel != null) {
                    try { onCancel.run(); } catch (Throwable ignored) {}
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(ctx, 46f), 1f);
            clp.rightMargin = dp(ctx, 8f);
            btnRow.addView(btnCancel, clp);
            // okColor 非 0：浅色填充 + 该色文字（危险操作按钮）；否则沿用强调色填充主按钮
            TextView btnOk = okColor != 0
                    ? dialogButton(ctx, okLabel, okColor, false, true)
                    : dialogButton(ctx, okLabel, ACCENT, true, true);
            try { btnOk.setTag(TAG_DIALOG_OK, Boolean.TRUE); } catch (Throwable ignored) {}
            btnOk.setOnClickListener(v -> {
                dismiss.run();
                if (onOk != null) {
                    try { onOk.run(); } catch (Throwable ignored) {}
                }
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, dp(ctx, 46f), 1f);
            olp.leftMargin = dp(ctx, 8f);
            btnRow.addView(btnOk, olp);
        }
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(ctx, 12f);
        inner.addView(btnRow, brlp);
    }
}
