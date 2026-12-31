package zes.grh.garaho;

import android.content.Intent;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import zes.grh.compat.Compat;
import zes.grh.core.grid.FocusAndLayerConfig;
import zes.grh.core.grid.Span;
import zes.grh.core.grid.Tile;
import zes.grh.core.keypad.GarahoKey;
import zes.grh.core.keypad.HardwareKeyController;
import zes.grh.core.keypad.SoftkeyBarView;
import zes.grh.ui.launcher.App;
import zes.grh.ui.launcher.Home;
import zes.grh.ui.launcher.LockScreen;
import zes.grh.ui.settings.BackupPanel;
import zes.grh.ui.settings.Presets;
import zes.grh.ui.settings.SettingsHistory;
import zes.grh.ui.settings.SettingsPanel;

/**
 * Pure-Java API 4+ Central Garaho Keypad Coordinator for Legacy Home (1:1 parity with Main).
 */
public final class GarahoHomeCoordinator implements HardwareKeyController.Listener {
    private final Home home;
    private final FrameLayout root;
    public final GarahoKey.KeyConfig keyConfig;
    public final HardwareKeyController keyController;
    public final SoftkeyBarView softkeyBar;

    private static final long IDLE_HIDE_DELAY_MS = 2800L;

    private GarahoDrawerView garahoDrawer;
    private LivePreviewOverlay livePreview;
    private final Handler idleHideHandler = new Handler(Looper.getMainLooper());
    private boolean idleBarHidden = false;
    private final Runnable idleHideRunnable = new Runnable() {
        @Override public void run() { applyIdleHideBottomBar(); }
    };

    public GarahoHomeCoordinator(Home home, FrameLayout root) {
        this.home = home;
        this.root = root;
        this.keyConfig = new GarahoKey.KeyConfig(home.p);
        this.keyController = new HardwareKeyController(keyConfig);
        this.softkeyBar = new SoftkeyBarView(home, home.p);
    }

    public void attachToHome() {
        keyController.listener = this;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(softkeyBar, lp);
        syncThemeAndInsets();
    }

    public void syncThemeAndInsets() {
        softkeyBar.reloadConfig();
        if (!softkeyBar.isAutoHideWhenIdle() && idleBarHidden) {
            idleBarHidden = false;
            idleHideHandler.removeCallbacks(idleHideRunnable);
        }
        softkeyBar.applyTheme(home.visuals.getSurface(), home.getInk(), home.getAccent());
        int reserved = softkeyBar.reservedHeightPx();
        if (home.board.extraBottomInsetPx != reserved) {
            home.board.extraBottomInsetPx = reserved;
            home.board.rebuild();
        }
        syncSoftkeys();
    }

    public void onResume() {
        keyController.barrier();
        idleBarHidden = false;
        syncThemeAndInsets();
        scheduleIdleBottomBarHide();
        if (SetupWizardDialog.shouldRun(home.p)) {
            home.board.post(new Runnable() { @Override public void run() { openSetupWizard(); } });
        }
    }

    public void onPause() {
        idleHideHandler.removeCallbacks(idleHideRunnable);
        keyController.barrier();
    }
    public void onBarrier() { keyController.barrier(); }

    private boolean isIdleAutoHideEligible() {
        return softkeyBar.isAutoHideWhenIdle()
            && softkeyBar.getMode() != SoftkeyBarView.MODE_HIDDEN
            && !home.isLockShowing()
            && !isGarahoDrawerOpen()
            && !isLivePreviewActive()
            && !home.board.isEditing()
            && !home.board.isKeypadMoving()
            && !home.board.isKeypadResizing()
            && keyController.getTwoLayerGroup() == 0
            && !home.isFinishing();
    }

    public void onUserActivity() {
        idleHideHandler.removeCallbacks(idleHideRunnable);
        if (idleBarHidden) {
            idleBarHidden = false;
            syncSoftkeys();
        }
        scheduleIdleBottomBarHide();
    }

    private void scheduleIdleBottomBarHide() {
        idleHideHandler.removeCallbacks(idleHideRunnable);
        if (isIdleAutoHideEligible()) {
            idleHideHandler.postDelayed(idleHideRunnable, IDLE_HIDE_DELAY_MS);
        }
    }

    private void applyIdleHideBottomBar() {
        if (!isIdleAutoHideEligible()) return;
        idleBarHidden = true;
        // Keep INVISIBLE (not GONE) so reserved bottom inset stays stable and tiles never jump.
        softkeyBar.setVisibility(View.INVISIBLE);
    }

    public boolean isLivePreviewActive() { return livePreview != null && livePreview.isActive(); }

    public boolean isGarahoDrawerOpen() { return garahoDrawer != null && garahoDrawer.getParent() != null; }

    public void closeGarahoDrawer() {
        if (garahoDrawer == null) return;
        ViewGroup p = (ViewGroup) garahoDrawer.getParent();
        if (p != null) p.removeView(garahoDrawer);
        garahoDrawer = null;
        keyController.barrier();
        home.ensureDesktopVisible();
        // Restore the Home relief/material stamps after the drawer view detaches
        // so Neumorphism shadows remain intact after Back/Hangup as well as on launch.
        home.prepare();
        if (home.board != null) home.board.invalidate();
        syncSoftkeys();
    }

    public boolean dispatchKeyEvent(KeyEvent event, LockScreen lockScreen) {
        onUserActivity();
        if (lockScreen != null) return lockScreen.handleKeypadEvent(event, keyConfig);
        if (livePreview != null && livePreview.isActive()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                return livePreview.handleKeyDown(keyConfig.resolveKey(event.getKeyCode(), event.getScanCode()), event.getRepeatCount());
            }
            return true;
        }
        keyController.twoLayerEnabled = !isGarahoDrawerOpen() && home.board.isSelectionState()
            && !home.board.isKeypadMoving() && !home.board.isKeypadResizing();
        return keyController.dispatch(event);
    }

    @Override
    public boolean onRepeatStep(GarahoKey key, int repeatCount) {
        if (isGarahoDrawerOpen()) return garahoDrawer.handleKeyStep(key);
        if (home.board.isKeypadMoving()) {
            int dx = key == GarahoKey.DPAD_LEFT ? -1 : (key == GarahoKey.DPAD_RIGHT ? 1 : 0);
            int dy = key == GarahoKey.DPAD_UP ? -1 : (key == GarahoKey.DPAD_DOWN ? 1 : 0);
            if (dx != 0 || dy != 0) home.board.stepKeypadMove(dx, dy);
            return true;
        }
        if (home.board.isKeypadResizing()) {
            int dw = key == GarahoKey.DPAD_LEFT ? -1 : (key == GarahoKey.DPAD_RIGHT ? 1 : 0);
            int dh = key == GarahoKey.DPAD_UP ? -1 : (key == GarahoKey.DPAD_DOWN ? 1 : 0);
            if (dw != 0 || dh != 0) home.board.stepKeypadResize(dw, dh);
            return true;
        }
        if (!home.board.isSelectionState() && repeatCount == 0) {
            if (key == GarahoKey.DPAD_LEFT && keyConfig.defaultLeftAction.length() > 0) { executeAction(keyConfig.defaultLeftAction); return true; }
            if (key == GarahoKey.DPAD_RIGHT && keyConfig.defaultRightAction.length() > 0) { executeAction(keyConfig.defaultRightAction); return true; }
        }
        home.board.handleDpadFocus(key);
        syncSoftkeys();
        return true;
    }

    @Override
    public boolean onShortPress(GarahoKey key) {
        if (isGarahoDrawerOpen()) {
            boolean h = garahoDrawer.handleShortPress(key);
            syncSoftkeys();
            return h;
        }
        if (home.board.isKeypadMoving()) {
            if (key == GarahoKey.OK) { home.board.commitKeypadMove(); keyController.barrier(); syncSoftkeys(); return true; }
            if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { home.board.cancelKeypadMove(); keyController.barrier(); syncSoftkeys(); return true; }
            return true;
        }
        if (home.board.isKeypadResizing()) {
            if (key == GarahoKey.OK) { home.board.commitKeypadResize(); keyController.barrier(); syncSoftkeys(); return true; }
            if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { home.board.cancelKeypadResize(); keyController.barrier(); syncSoftkeys(); return true; }
            return true;
        }
        if (handleDedicated(key, false)) return true;

        if (home.board.isStatusBarFocused()) {
            if (key == GarahoKey.OK) {
                if (keyConfig.statusBarSwap) openControlCenter(); else expandNotifications();
                return true;
            }
            if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { home.board.exitSelectionState(); syncSoftkeys(); return true; }
            if (key == GarahoKey.SOFT_LEFT_BOTTOM) { openControlCenter(); return true; }
            return false;
        }

        if (!home.board.isSelectionState()) {
            if (key.isDialChar()) {
                try {
                    home.startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(String.valueOf(key.dialChar())))));
                } catch (Throwable ignored) {}
                return true;
            }
            if (key == GarahoKey.OK) { openGarahoDrawer(); return true; }
            // HOME_DEFAULT softkeys: left-top opens notifications, left-bottom
            // opens the desktop edit menu, matching the softkey bar labels.
            if (key == GarahoKey.SOFT_LEFT_TOP) { expandNotifications(); return true; }
            if (key == GarahoKey.SOFT_LEFT_BOTTOM) { openDesktopEditMenu(); return true; }
            if (key == GarahoKey.SOFT_RIGHT_BOTTOM) { openControlCenter(); return true; }
            if (key == GarahoKey.SOFT_RIGHT_TOP) { openGarahoSettings(); return true; }
            if (key == GarahoKey.BACK || key == GarahoKey.HOME) { home.board.first(); return true; }
            return false;
        }

        if (key.grid3x4Index() >= 0) {
            Span sp = home.board.resolveNumericTile(key);
            if (sp != null) {
                home.board.focusNavigator.focusTile(sp, true);
                home.board.invalidate();
                if (home.board.layerConfig.numericDirectLaunch) activateTile(sp);
                syncSoftkeys();
            }
            return true;
        }
        if (key == GarahoKey.OK) {
            Span sp = findFocusedSpan();
            if (sp != null) activateTile(sp); else openGarahoDrawer();
            return true;
        }
        if (key == GarahoKey.BACK || key == GarahoKey.SOFT_RIGHT_BOTTOM) { home.board.exitSelectionState(); syncSoftkeys(); return true; }
        if (key == GarahoKey.SOFT_LEFT_BOTTOM) {
            Span sp = findFocusedSpan();
            if (sp != null) openTileContextMenu(sp, false); else openDesktopEditMenu();
            return true;
        }
        if (key == GarahoKey.SOFT_LEFT_TOP) {
            String fid = home.board.getFocusedTileId();
            if (fid != null && !home.isLocked()) { home.board.beginKeypadMove(fid); syncSoftkeys(); }
            return true;
        }
        if (key == GarahoKey.SOFT_RIGHT_TOP) { openGarahoDrawer(); return true; }
        return false;
    }

    @Override
    public boolean onLongPress(GarahoKey key) {
        if (isGarahoDrawerOpen()) return garahoDrawer.handleLongPress(key);
        if (handleDedicated(key, true)) return true;
        if (home.board.isStatusBarFocused() && key == GarahoKey.OK) {
            if (keyConfig.statusBarSwap) expandNotifications(); else openControlCenter();
            return true;
        }
        if (!home.board.isSelectionState() && key == GarahoKey.OK) { openGarahoSettings(); return true; }
        if (home.board.isSelectionState() && key == GarahoKey.OK) {
            Span sp = findFocusedSpan();
            if (sp != null) openTileContextMenu(sp, false);
            return true;
        }
        return false;
    }

    @Override public void onTwoLayerChanged(int group) { syncSoftkeys(); }

    @Override
    public boolean onTwoLayerDigit(int group, int digit) {
        String act = (group == 1) ? keyConfig.group1[digit] : keyConfig.group2[digit];
        syncSoftkeys();
        if (act != null && act.length() > 0) { executeAction(act); return true; }
        Toast.makeText(home, "Slot unbound / 快捷槽未绑定", Toast.LENGTH_SHORT).show();
        return true;
    }

    private Span findFocusedSpan() {
        String fid = home.board.getFocusedTileId();
        if (fid == null) return null;
        for (int i = 0; i < home.model.layout.spans.size(); i++) {
            if (home.model.layout.spans.get(i).tile.id.equals(fid)) return home.model.layout.spans.get(i);
        }
        return null;
    }

    private boolean handleDedicated(GarahoKey key, boolean lng) {
        String act = "";
        if (key == GarahoKey.F1) act = lng ? keyConfig.f1Long : keyConfig.f1Short;
        else if (key == GarahoKey.F2) act = lng ? keyConfig.f2Long : keyConfig.f2Short;
        else if (key == GarahoKey.F3) act = lng ? keyConfig.f3Long : keyConfig.f3Short;
        else if (key == GarahoKey.MAIL) act = keyConfig.mailKeyAction;
        else if (key == GarahoKey.BROWSER) act = keyConfig.browserKeyAction;
        else if (key == GarahoKey.CAMERA) act = keyConfig.cameraKeyAction;
        else return false;
        if (act == null || act.length() == 0) return false;
        executeAction(act);
        return true;
    }

    public void executeAction(String act) {
        keyController.barrier();
        if (act.startsWith(GarahoKey.KeyAction.APP_PREFIX)) {
            App a = home.model.installed.get(act.substring(GarahoKey.KeyAction.APP_PREFIX.length()));
            if (a != null) home.launch(a);
            return;
        }
        if (GarahoKey.KeyAction.OPEN_DRAWER.equals(act)) openGarahoDrawer();
        else if (GarahoKey.KeyAction.OPEN_SETTINGS.equals(act)) openGarahoSettings();
        else if (GarahoKey.KeyAction.CONTROL_CENTER.equals(act)) openControlCenter();
        else if (GarahoKey.KeyAction.MUSIC_CONTROL.equals(act)) openMusicControlScreen();
        else if (GarahoKey.KeyAction.NOTIFICATIONS.equals(act)) expandNotifications();
        else if (GarahoKey.KeyAction.DESKTOP_EDIT.equals(act)) openDesktopEditMenu();
        else if (GarahoKey.KeyAction.LOCK_SCREEN.equals(act)) home.showLockScreen();
        else if (GarahoKey.KeyAction.WEATHER.equals(act)) openWeatherDetail();
    }

    private void expandNotifications() {
        boolean ok = false;
        try {
            Object sb = home.getSystemService("statusbar");
            Class<?> cls = Class.forName("android.app.StatusBarManager");
            Method m;
            try { m = cls.getMethod("expandNotificationsPanel"); }
            catch (NoSuchMethodException e) { m = cls.getMethod("expand"); }
            m.invoke(sb);
            ok = true;
        } catch (Throwable ignored) {}
        if (!ok) openControlCenter();
    }

    public void activateTile(Span sp) {
        keyController.barrier();
        String id = sp.tile.id;
        if ("drawer".equals(id)) openGarahoDrawer();
        else if ("settings".equals(id)) openGarahoSettings();
        else if ("control_center".equals(id) || "controls".equals(id)) openControlCenter();
        else if ("music".equals(id)) openMusicControlScreen();
        else if ("calendar".equals(id)) DetailPages.showCalendarDetail(home, keyConfig, home.visuals.getSurface(), home.getInk(), home.getAccent());
        else if ("weather".equals(id)) openWeatherDetail();
        else {
            App a = home.model.installed.get(id);
            if (a != null) home.launch(a);
            else home.tap(sp, new RectF(), 0.5f, 0.5f);
        }
    }

    public void openGarahoDrawer() {
        if (isGarahoDrawerOpen()) return;
        keyController.barrier();
        garahoDrawer = new GarahoDrawerView(home, keyConfig, new GarahoDrawerView.Callbacks() {
            @Override public void onClose() { closeGarahoDrawer(); }
            @Override public void onOpenApp(App app, RectF r) { keyController.barrier(); home.launch(app); }
            @Override public void onOpenAppMenu(App app) { openAppContextMenu(app, true, null); }
        });
        root.addView(garahoDrawer, new FrameLayout.LayoutParams(-1, -1));
        syncSoftkeys();
    }

    public void openControlCenter() {
        keyController.barrier();
        new ControlCenterScreen(home, keyConfig, home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new Runnable() { @Override public void run() { keyController.barrier(); syncSoftkeys(); } }).show();
    }

    public void openMusicControlScreen() {
        keyController.barrier();
        new MusicControlScreen(home, keyConfig, home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new Runnable() { @Override public void run() { keyController.barrier(); syncSoftkeys(); } }).show();
    }

    public void openWeatherDetail() {
        keyController.barrier();
        DetailPages.showWeatherDetail(home, keyConfig, home.weather, home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new Runnable() { @Override public void run() { home.weather.settings(); } });
    }

    public void openSetupWizard() {
        keyController.barrier();
        new SetupWizardDialog(home, home.p, keyConfig, home.board.layerConfig,
            home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new SetupWizardDialog.Callbacks() {
                @Override public void onApplyGrid(int c, int r, int preset) {
                    Compat.apply(home.p.edit().putInt("cols", c).putInt("rows", r));
                    if (preset >= 0) home.model.applyHomePreset(preset);
                    else home.model.adaptSizesForColumns(c);
                    home.refresh();
                }
                @Override public void onOpenPermissions() { openPermissionsScreen(); }
                @Override public void onOpenBackupImport() { BackupPanel.showBackupCenter(home); }
                @Override public void onFinished() { keyController.barrier(); syncThemeAndInsets(); home.refresh(); }
            }).show();
    }

    public void openPermissionsScreen() {
        keyController.barrier();
        int total = 0;
        for (int i = 0; i < home.model.tiles.size(); i++) if (home.model.tiles.get(i).id.startsWith("widget/")) total++;
        new GarahoPermissionsScreen(home, keyConfig, home.visuals.getSurface(), home.getInk(), home.getAccent(),
            home.widgetViews.size() + "/" + total).show();
    }

    public void openHiddenApps() {
        keyController.barrier();
        List<App> list = new ArrayList<App>(home.model.installed.values());
        new HiddenAppsDialog(home, keyConfig, list, home.model.hidden, home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new Runnable() { @Override public void run() { home.model.save(); home.refresh(); if (garahoDrawer != null) garahoDrawer.reloadApps(); } }).show();
    }

    public void openGarahoSettings() {
        keyController.barrier();
        SettingsHistory.recordCurrent(home);
        new GarahoSettingsScreen(home, home.p, keyConfig, home.board.layerConfig,
            home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new GarahoSettingsScreen.Callbacks() {
                @Override public void onSettingsChanged() { syncThemeAndInsets(); home.refresh(); home.board.invalidate(); }
                @Override public void onApplyGrid(int c, int r, int preset) {
                    Compat.apply(home.p.edit().putInt("cols", c).putInt("rows", r));
                    if (preset >= 0) home.model.applyHomePreset(preset); else home.model.adaptSizesForColumns(c);
                    home.refresh();
                }
                @Override public void onLaunchLivePreview(boolean drw, List<LivePreviewOverlay.PreviewParam> ps) {
                    if (drw && !isGarahoDrawerOpen()) openGarahoDrawer();
                    livePreview = new LivePreviewOverlay(home, root, ps, home.getAccent(), new LivePreviewOverlay.OnFinished() {
                        @Override public void onFinished(boolean committed) { livePreview = null; keyController.barrier(); syncThemeAndInsets(); home.refresh(); }
                    });
                    livePreview.start(); syncSoftkeys();
                }
                @Override public void onOpenThemeEditor() { home.visuals.themeSettings(); }
                @Override public void onOpenIconEditor() { home.visuals.iconSettings(); }
                @Override public void onOpenMotionEditor() { home.motion.settings(); }
                @Override public void onOpenClockEditor() { home.widgets.editClock(2, 2); }
                @Override public void onOpenWeatherSettings() { home.weather.settings(); }
                @Override public void onOpenControlCenter() { openControlCenter(); }
                @Override public void onOpenBackupPanel() { BackupPanel.showBackupCenter(home); }
                @Override public void onOpenPresetsPanel() { Presets.showPresets(home); }
                @Override public void onOpenPermissions() { openPermissionsScreen(); }
                @Override public void onOpenHiddenApps() { openHiddenApps(); }
                @Override public void onOpenSetupWizard() { openSetupWizard(); }
                @Override public void onOpenLegacySettings() { new SettingsPanel(home).main(); }
                @Override public boolean onUndo() { return SettingsHistory.restoreLatest(home); }
                @Override public void onResetAll() { Compat.apply(home.p.edit().clear()); keyConfig.resetDefaults(); home.finish(); home.startActivity(home.getIntent()); }
                @Override public void onDismissed() { keyController.barrier(); syncThemeAndInsets(); }
            }).show();
    }

    public void openTileContextMenu(final Span sp, boolean fromDrawer) {
        App a = home.model.installed.get(sp.tile.id);
        if (a != null) { openAppContextMenu(a, fromDrawer, sp.tile); return; }
        keyController.barrier();
        ContextMenuDialog m = new ContextMenuDialog(home, keyConfig, sp.tile.id, home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new Runnable() { @Override public void run() { keyController.barrier(); syncSoftkeys(); } });
        m.add("Open / 打开", new Runnable() { @Override public void run() { activateTile(sp); } });
        if (!home.isLocked()) {
            m.add("Move Tile / 移动", new Runnable() { @Override public void run() { home.board.beginKeypadMove(sp.tile.id); syncSoftkeys(); } });
            m.add("Resize Tile / 调尺寸", new Runnable() { @Override public void run() { home.board.beginKeypadResize(sp.tile.id); syncSoftkeys(); } });
        }
        m.add("8×8 Sub-Grid Editor / 8×8 子网格布局", new Runnable() { @Override public void run() { openSubGridEditor(sp); } });
        m.add("Toggle Transparent 0% / 切纯透明", new Runnable() { @Override public void run() {
            FocusAndLayerConfig.PerTileOverride ov = new FocusAndLayerConfig.PerTileOverride();
            ov.bgOpacity = Integer.valueOf(home.board.layerConfig.effectiveBgOpacity(sp.tile.id) == 0 ? 100 : 0);
            home.board.layerConfig.setOverride(sp.tile.id, ov);
            home.board.invalidate();
        }});
        if (!home.isLocked()) {
            m.add("Remove from Home / 移除", true, "Confirm remove?", new Runnable() { @Override public void run() { home.removeTileAnimated(sp.tile); } });
        }
        m.show();
    }

    private void openAppContextMenu(final App app, boolean fromDrawer, final Tile tile) {
        keyController.barrier();
        ContextMenuDialog m = new ContextMenuDialog(home, keyConfig, app.name, home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new Runnable() { @Override public void run() { keyController.barrier(); syncSoftkeys(); } });
        m.add("Open App / 打开", new Runnable() { @Override public void run() { home.launch(app); } });
        if (fromDrawer) {
            m.add("Pin to Home / 固定到桌面", new Runnable() { @Override public void run() { home.pin(app.id); } });
            m.add("Free Move in Drawer / 抽屉移动", new Runnable() { @Override public void run() { if (garahoDrawer != null) garahoDrawer.startFreeMove(); } });
        } else if (tile != null && !home.isLocked()) {
            m.add("Move Tile / 移动磁贴", new Runnable() { @Override public void run() { home.board.beginKeypadMove(tile.id); syncSoftkeys(); } });
            m.add("Resize Tile / 调整尺寸", new Runnable() { @Override public void run() { home.board.beginKeypadResize(tile.id); syncSoftkeys(); } });
            m.add("Toggle Transparent 0% / 纯透明背景", new Runnable() { @Override public void run() {
                FocusAndLayerConfig.PerTileOverride ov = new FocusAndLayerConfig.PerTileOverride();
                ov.bgOpacity = Integer.valueOf(home.board.layerConfig.effectiveBgOpacity(tile.id) == 0 ? 100 : 0);
                home.board.layerConfig.setOverride(tile.id, ov);
                home.board.invalidate();
            }});
            m.add("Unpin from Home / 取消固定", new Runnable() { @Override public void run() { home.removeTileAnimated(tile); } });
        }
        m.add("Bind F1 Shortcut / 绑定 F1", new Runnable() { @Override public void run() {
            keyConfig.f1Short = GarahoKey.KeyAction.APP_PREFIX + app.id; keyConfig.save();
            Toast.makeText(home, "F1 → " + app.name, Toast.LENGTH_SHORT).show();
        }});
        m.add("Hide App / 隐藏应用", true, "Hide from Home & Drawer?", new Runnable() { @Override public void run() {
            home.model.hidden.add(app.id); home.model.save(); home.refresh();
            if (garahoDrawer != null) garahoDrawer.reloadApps();
        }});
        m.add("Uninstall / 卸载", true, "Uninstall " + app.name + "?", new Runnable() { @Override public void run() {
            try { home.startActivity(new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.getPackageName(), null))); } catch (Throwable ignored) {}
        }});
        m.show();
    }

    private void openSubGridEditor(Span sp) {
        List<KeypadSubGridEditorDialog.PartItem> parts = new ArrayList<KeypadSubGridEditorDialog.PartItem>();
        String sfx = sp.w + "x" + sp.h;
        String[] keys = "clock".equals(sp.tile.id) ? new String[] { "time", "date" } : new String[] { "primary", "secondary" };
        for (int i = 0; i < keys.length; i++) {
            String base = "garaho.subgrid." + sp.tile.id + "." + sfx + "." + keys[i];
            parts.add(new KeypadSubGridEditorDialog.PartItem(keys[i], keys[i],
                home.p.getInt(base + ".dx", 0), home.p.getInt(base + ".dy", 0),
                home.p.getInt(base + ".scale", 100), home.p.getInt(base + ".alpha", 100)));
        }
        new KeypadSubGridEditorDialog(home, home.p, keyConfig, sp.tile.id, sp.tile.id, sp.w, sp.h, parts,
            home.visuals.getSurface(), home.getInk(), home.getAccent(), new Runnable() {
                @Override public void run() { home.board.invalidate(); }
            }).show();
    }

    public void openDesktopEditMenu() {
        keyController.barrier();
        ContextMenuDialog m = new ContextMenuDialog(home, keyConfig, "Desktop Edit / 桌面编辑",
            home.visuals.getSurface(), home.getInk(), home.getAccent(),
            new Runnable() { @Override public void run() { keyController.barrier(); syncSoftkeys(); } });
        m.add("Open App Drawer / 应用抽屉", new Runnable() { @Override public void run() { openGarahoDrawer(); } });
        m.add("Add Control Center Tile / 控制中心", new Runnable() { @Override public void run() { home.pin("control_center"); } });
        m.add("Add Clock Widget / 时钟", new Runnable() { @Override public void run() { home.pin("clock"); } });
        m.add("Add Calendar Widget / 日历", new Runnable() { @Override public void run() { home.pin("calendar"); } });
        m.add("Add Weather Widget / 天气", new Runnable() { @Override public void run() { home.pin("weather"); } });
        m.add("Add Music Widget / 音乐", new Runnable() { @Override public void run() { home.pin("music"); } });
        m.add("Add 3rd-Party Widget / 第三方小组件", new Runnable() { @Override public void run() { home.pickAppWidget(); } });
        m.add("Undo Layout Change / 撤销布局", new Runnable() { @Override public void run() { if (home.model.undoLastLayoutChange()) home.refresh(); } });
        m.add("35Garaho Settings / 设置", new Runnable() { @Override public void run() { openGarahoSettings(); } });
        m.show();
    }

    public void syncSoftkeys() {
        // The lock page handles its own unlock keys; hide the Home softkey bar while locked.
        if (home.isLockShowing()) {
            idleHideHandler.removeCallbacks(idleHideRunnable);
            idleBarHidden = false;
            softkeyBar.setVisibility(View.GONE);
            return;
        }
        if (isGarahoDrawerOpen()) {
            idleHideHandler.removeCallbacks(idleHideRunnable);
            idleBarHidden = false;
            softkeyBar.setVisibility(View.GONE);
            return;
        }
        if (idleBarHidden && !isIdleAutoHideEligible()) {
            idleBarHidden = false;
        }
        if (softkeyBar.getMode() == SoftkeyBarView.MODE_HIDDEN) {
            softkeyBar.setVisibility(View.GONE);
        } else if (idleBarHidden) {
            softkeyBar.setVisibility(View.INVISIBLE);
        } else {
            softkeyBar.setVisibility(View.VISIBLE);
        }
        int scene;
        if (livePreview != null && livePreview.isActive()) scene = SoftkeyBarView.SCENE_PREVIEW;
        else if (keyController.getTwoLayerGroup() == 1) scene = SoftkeyBarView.SCENE_TWO_LAYER_1;
        else if (keyController.getTwoLayerGroup() == 2) scene = SoftkeyBarView.SCENE_TWO_LAYER_2;
        else if (home.board.isKeypadMoving()) scene = SoftkeyBarView.SCENE_TILE_MOVE;
        else if (home.board.isKeypadResizing()) scene = SoftkeyBarView.SCENE_TILE_RESIZE;
        else if (home.board.isStatusBarFocused()) scene = SoftkeyBarView.SCENE_HOME_STATUS_BAR;
        else if (home.board.isSelectionState()) scene = SoftkeyBarView.SCENE_HOME_SELECTED;
        else if (keyConfig.showF1F3StripInDefault) scene = SoftkeyBarView.SCENE_F_STRIP;
        else scene = SoftkeyBarView.SCENE_HOME_DEFAULT;
        softkeyBar.applyDefaultScene(scene, keyConfig);
        scheduleIdleBottomBarHide();
    }
}
