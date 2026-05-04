package com.termux.app;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.RelativeLayout;
import android.widget.Toast;

import com.termux.R;
import com.termux.app.api.file.FileReceiverActivity;
import com.termux.app.ssh.SshBookmark;
import com.termux.app.ssh.SshBookmarkManager;
import com.termux.app.ssh.SshManagerActivity;
import com.termux.app.terminal.io.TextMacroManager;
import com.termux.app.terminal.TermuxActivityRootView;
import com.termux.app.terminal.TermuxTerminalSessionActivityClient;
import com.termux.app.terminal.io.TermuxTerminalExtraKeys;
import com.termux.shared.activities.ReportActivity;
import com.termux.shared.activity.ActivityUtils;
import com.termux.shared.activity.media.AppCompatActivityUtils;
import com.termux.shared.data.IntentUtils;
import com.termux.shared.android.PermissionUtils;
import com.termux.shared.data.DataUtils;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.TermuxConstants.TERMUX_APP.TERMUX_ACTIVITY;
import com.termux.app.activities.HelpActivity;
import com.termux.app.activities.SettingsActivity;
import com.termux.shared.termux.crash.TermuxCrashUtils;
import com.termux.shared.termux.settings.preferences.TermuxAppSharedPreferences;
import com.termux.app.terminal.TermuxSessionsListViewController;
import com.termux.app.terminal.io.TerminalToolbarViewPager;
import com.termux.app.terminal.TermuxTerminalViewClient;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.shared.termux.interact.TextInputDialogUtils;
import com.termux.shared.logger.Logger;
import com.termux.shared.termux.TermuxUtils;
import com.termux.shared.termux.settings.properties.TermuxAppSharedProperties;
import com.termux.shared.termux.theme.TermuxThemeUtils;
import com.termux.shared.theme.NightMode;
import com.termux.shared.view.ViewUtils;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.viewpager.widget.ViewPager;

import java.util.Arrays;

/**
 * A terminal emulator activity.
 * <p/>
 * See
 * <ul>
 * <li>http://www.mongrel-phones.com.au/default/how_to_make_a_local_service_and_bind_to_it_in_android</li>
 * <li>https://code.google.com/p/android/issues/detail?id=6426</li>
 * </ul>
 * about memory leaks.
 */
public final class TermuxActivity extends AppCompatActivity implements ServiceConnection {

    /**
     * The connection to the {@link TermuxService}. Requested in {@link #onCreate(Bundle)} with a call to
     * {@link #bindService(Intent, ServiceConnection, int)}, and obtained and stored in
     * {@link #onServiceConnected(ComponentName, IBinder)}.
     */
    TermuxService mTermuxService;

    /**
     * The {@link TerminalView} shown in  {@link TermuxActivity} that displays the terminal.
     */
    TerminalView mTerminalView;

    /**
     *  The {@link TerminalViewClient} interface implementation to allow for communication between
     *  {@link TerminalView} and {@link TermuxActivity}.
     */
    TermuxTerminalViewClient mTermuxTerminalViewClient;

    /**
     *  The {@link TerminalSessionClient} interface implementation to allow for communication between
     *  {@link TerminalSession} and {@link TermuxActivity}.
     */
    TermuxTerminalSessionActivityClient mTermuxTerminalSessionActivityClient;

    /**
     * Termux app shared preferences manager.
     */
    private TermuxAppSharedPreferences mPreferences;

    /**
     * Termux app SharedProperties loaded from termux.properties
     */
    private TermuxAppSharedProperties mProperties;

    /**
     * The root view of the {@link TermuxActivity}.
     */
    TermuxActivityRootView mTermuxActivityRootView;

    /**
     * The space at the bottom of {@link @mTermuxActivityRootView} of the {@link TermuxActivity}.
     */
    View mTermuxActivityBottomSpaceView;

    /**
     * The terminal extra keys view.
     */
    ExtraKeysView mExtraKeysView;

    /**
     * The client for the {@link #mExtraKeysView}.
     */
    TermuxTerminalExtraKeys mTermuxTerminalExtraKeys;

    /**
     * The termux sessions list controller.
     */
    TermuxSessionsListViewController mTermuxSessionListViewController;

    /** SSH bookmark storage manager. */
    private SshBookmarkManager mSshBookmarkManager;

    /** Text macro (shortcut buttons) storage manager. */
    private TextMacroManager mTextMacroManager;

    /** Maps each SSH session to the set of AI tools detected on its remote server. */
    private final java.util.HashMap<TerminalSession, java.util.Set<String>> mSessionAiTools = new java.util.HashMap<>();

    /** Sessions that were started with an SSH bookmark command. */
    private final java.util.Set<TerminalSession> mSshSessions =
        java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    /** Sessions where the user is currently inside Claude or Codex. */
    private final java.util.Set<TerminalSession> mAiToolSessions =
        java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());

    /**
     * The {@link TermuxActivity} broadcast receiver for various things like terminal style configuration changes.
     */
    private final BroadcastReceiver mTermuxActivityBroadcastReceiver = new TermuxActivityBroadcastReceiver();

    /**
     * The last toast shown, used cancel current toast before showing new in {@link #showToast(String, boolean)}.
     */
    Toast mLastToast;

    /**
     * If between onResume() and onStop(). Note that only one session is in the foreground of the terminal view at the
     * time, so if the session causing a change is not in the foreground it should probably be treated as background.
     */
    private boolean mIsVisible;

    /**
     * If onResume() was called after onCreate().
     */
    private boolean mIsOnResumeAfterOnCreate = false;

    /**
     * If activity was restarted like due to call to {@link #recreate()} after receiving
     * {@link TERMUX_ACTIVITY#ACTION_RELOAD_STYLE}, system dark night mode was changed or activity
     * was killed by android.
     */
    private boolean mIsActivityRecreated = false;

    /**
     * The {@link TermuxActivity} is in an invalid state and must not be run.
     */
    private boolean mIsInvalidState;

    private int mNavBarHeight;

    private float mTerminalToolbarDefaultHeight;


    private static final int REQUEST_SSH_MANAGER = 1001;

    private static final int CONTEXT_MENU_SELECT_URL_ID = 0;
    private static final int CONTEXT_MENU_SHARE_TRANSCRIPT_ID = 1;
    private static final int CONTEXT_MENU_SHARE_SELECTED_TEXT = 10;
    private static final int CONTEXT_MENU_AUTOFILL_USERNAME = 11;
    private static final int CONTEXT_MENU_AUTOFILL_PASSWORD = 2;
    private static final int CONTEXT_MENU_RESET_TERMINAL_ID = 3;
    private static final int CONTEXT_MENU_KILL_PROCESS_ID = 4;
    private static final int CONTEXT_MENU_STYLING_ID = 5;
    private static final int CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON = 6;
    private static final int CONTEXT_MENU_HELP_ID = 7;
    private static final int CONTEXT_MENU_SETTINGS_ID = 8;
    private static final int CONTEXT_MENU_REPORT_ID = 9;

    private static final String ARG_TERMINAL_TOOLBAR_TEXT_INPUT = "terminal_toolbar_text_input";
    private static final String ARG_ACTIVITY_RECREATED = "activity_recreated";

    private static final String LOG_TAG = "TermuxActivity";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        Logger.logDebug(LOG_TAG, "onCreate");
        mIsOnResumeAfterOnCreate = true;

        if (savedInstanceState != null)
            mIsActivityRecreated = savedInstanceState.getBoolean(ARG_ACTIVITY_RECREATED, false);

        // Delete ReportInfo serialized object files from cache older than 14 days
        ReportActivity.deleteReportInfoFilesOlderThanXDays(this, 14, false);

        // Load Termux app SharedProperties from disk
        mProperties = TermuxAppSharedProperties.getProperties();
        reloadProperties();

        setActivityTheme();

        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_termux);

        // Load termux shared preferences
        // This will also fail if TermuxConstants.TERMUX_PACKAGE_NAME does not equal applicationId
        mPreferences = TermuxAppSharedPreferences.build(this, true);
        if (mPreferences == null) {
            // An AlertDialog should have shown to kill the app, so we don't continue running activity code
            mIsInvalidState = true;
            return;
        }

        setMargins();

        mTermuxActivityRootView = findViewById(R.id.activity_termux_root_view);
        mTermuxActivityRootView.setActivity(this);
        mTermuxActivityBottomSpaceView = findViewById(R.id.activity_termux_bottom_space_view);
        mTermuxActivityRootView.setOnApplyWindowInsetsListener(new TermuxActivityRootView.WindowInsetsListener());

        View content = findViewById(android.R.id.content);
        content.setOnApplyWindowInsetsListener((v, insets) -> {
            mNavBarHeight = insets.getSystemWindowInsetBottom();
            return insets;
        });

        if (mProperties.isUsingFullScreen()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }

        mSshBookmarkManager = new SshBookmarkManager(this);
        mTextMacroManager = new TextMacroManager(this);

        setTermuxTerminalViewAndClients();

        setTerminalToolbarView(savedInstanceState);

        setSettingsButtonView();

        setNewSessionButtonView();

        setToggleKeyboardView();

        setSshAddButton();

        setSshManagerButton();

        setSessionsDrawerButton();

        setThemePickerButton();

        setFontPickerButton();

        setAiFloatingButtons();

        setupPhraseBar();

        setupLocalLlm();

        registerForContextMenu(mTerminalView);

        FileReceiverActivity.updateFileReceiverActivityComponentsState(this);

        try {
            // Start the {@link TermuxService} and make it run regardless of who is bound to it
            Intent serviceIntent = new Intent(this, TermuxService.class);
            startService(serviceIntent);

            // Attempt to bind to the service, this will call the {@link #onServiceConnected(ComponentName, IBinder)}
            // callback if it succeeds.
            if (!bindService(serviceIntent, this, 0))
                throw new RuntimeException("bindService() failed");
        } catch (Exception e) {
            Logger.logStackTraceWithMessage(LOG_TAG,"TermuxActivity failed to start TermuxService", e);
            Logger.showToast(this,
                getString(e.getMessage() != null && e.getMessage().contains("app is in background") ?
                    R.string.error_termux_service_start_failed_bg : R.string.error_termux_service_start_failed_general),
                true);
            mIsInvalidState = true;
            return;
        }

        // Send the {@link TermuxConstants#BROADCAST_TERMUX_OPENED} broadcast to notify apps that Termux
        // app has been opened.
        TermuxUtils.sendTermuxOpenedBroadcast(this);
    }

    @Override
    public void onStart() {
        super.onStart();

        Logger.logDebug(LOG_TAG, "onStart");

        if (mIsInvalidState) return;

        mIsVisible = true;

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onStart();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onStart();

        if (mPreferences.isTerminalMarginAdjustmentEnabled())
            addTermuxActivityRootViewGlobalLayoutListener();

        registerTermuxActivityBroadcastReceiver();
    }

    @Override
    public void onResume() {
        super.onResume();

        Logger.logVerbose(LOG_TAG, "onResume");

        if (mIsInvalidState) return;

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onResume();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onResume();

        // Check if a crash happened on last run of the app or if a plugin crashed and show a
        // notification with the crash details if it did
        TermuxCrashUtils.notifyAppCrashFromCrashLogFile(this, LOG_TAG);

        mIsOnResumeAfterOnCreate = false;
    }

    @Override
    protected void onStop() {
        super.onStop();

        Logger.logDebug(LOG_TAG, "onStop");

        if (mIsInvalidState) return;

        mIsVisible = false;

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onStop();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onStop();

        removeTermuxActivityRootViewGlobalLayoutListener();

        unregisterTermuxActivityBroadcastReceiver();
        getDrawer().closeDrawers();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        Logger.logDebug(LOG_TAG, "onDestroy");

        if (mIsInvalidState) return;

        if (mTermuxService != null) {
            // Do not leave service and session clients with references to activity.
            mTermuxService.unsetTermuxTerminalSessionClient();
            mTermuxService = null;
        }

        try {
            unbindService(this);
        } catch (Exception e) {
            // ignore.
        }
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle savedInstanceState) {
        Logger.logVerbose(LOG_TAG, "onSaveInstanceState");

        super.onSaveInstanceState(savedInstanceState);
        saveTerminalToolbarTextInput(savedInstanceState);
        savedInstanceState.putBoolean(ARG_ACTIVITY_RECREATED, true);
    }





    /**
     * Part of the {@link ServiceConnection} interface. The service is bound with
     * {@link #bindService(Intent, ServiceConnection, int)} in {@link #onCreate(Bundle)} which will cause a call to this
     * callback method.
     */
    @Override
    public void onServiceConnected(ComponentName componentName, IBinder service) {
        Logger.logDebug(LOG_TAG, "onServiceConnected");

        mTermuxService = ((TermuxService.LocalBinder) service).service;

        setTermuxSessionsListView();
        setSshBookmarksListView();

        final Intent intent = getIntent();
        setIntent(null);

        if (mTermuxService.isTermuxSessionsEmpty()) {
            if (mIsVisible) {
                TermuxInstaller.setupBootstrapIfNeeded(TermuxActivity.this, () -> {
                    if (mTermuxService == null) return; // Activity might have been destroyed.
                    try {
                        boolean launchFailsafe = false;
                        if (intent != null && intent.getExtras() != null) {
                            launchFailsafe = intent.getExtras().getBoolean(TERMUX_ACTIVITY.EXTRA_FAILSAFE_SESSION, false);
                        }
                        mTermuxTerminalSessionActivityClient.addNewSession(launchFailsafe, null);
                        maybeAutoInstallSsh();
                    } catch (WindowManager.BadTokenException e) {
                        // Activity finished - ignore.
                    }
                });
            } else {
                // The service connected while not in foreground - just bail out.
                finishActivityIfNotFinishing();
            }
        } else {
            // If termux was started from launcher "New session" shortcut and activity is recreated,
            // then the original intent will be re-delivered, resulting in a new session being re-added
            // each time.
            if (!mIsActivityRecreated && intent != null && Intent.ACTION_RUN.equals(intent.getAction())) {
                // Android 7.1 app shortcut from res/xml/shortcuts.xml.
                boolean isFailSafe = intent.getBooleanExtra(TERMUX_ACTIVITY.EXTRA_FAILSAFE_SESSION, false);
                mTermuxTerminalSessionActivityClient.addNewSession(isFailSafe, null);
            } else {
                mTermuxTerminalSessionActivityClient.setCurrentSession(mTermuxTerminalSessionActivityClient.getCurrentStoredSessionOrLast());
            }
        }

        // Update the {@link TerminalSession} and {@link TerminalEmulator} clients.
        mTermuxService.setTermuxTerminalSessionClient(mTermuxTerminalSessionActivityClient);
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        Logger.logDebug(LOG_TAG, "onServiceDisconnected");

        // Respect being stopped from the {@link TermuxService} notification action.
        finishActivityIfNotFinishing();
    }






    private void reloadProperties() {
        mProperties.loadTermuxPropertiesFromDisk();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onReloadProperties();
    }



    private void setActivityTheme() {
        // Update NightMode.APP_NIGHT_MODE
        TermuxThemeUtils.setAppNightMode(mProperties.getNightMode());

        // Set activity night mode. If NightMode.SYSTEM is set, then android will automatically
        // trigger recreation of activity when uiMode/dark mode configuration is changed so that
        // day or night theme takes affect.
        AppCompatActivityUtils.setNightMode(this, NightMode.getAppNightMode().getName(), true);
    }

    private void setMargins() {
        RelativeLayout relativeLayout = findViewById(R.id.activity_termux_root_relative_layout);
        int marginHorizontal = mProperties.getTerminalMarginHorizontal();
        int marginVertical = mProperties.getTerminalMarginVertical();
        ViewUtils.setLayoutMarginsInDp(relativeLayout, marginHorizontal, marginVertical, marginHorizontal, marginVertical);
    }



    public void addTermuxActivityRootViewGlobalLayoutListener() {
        getTermuxActivityRootView().getViewTreeObserver().addOnGlobalLayoutListener(getTermuxActivityRootView());
    }

    public void removeTermuxActivityRootViewGlobalLayoutListener() {
        if (getTermuxActivityRootView() != null)
            getTermuxActivityRootView().getViewTreeObserver().removeOnGlobalLayoutListener(getTermuxActivityRootView());
    }



    private void setTermuxTerminalViewAndClients() {
        // Set termux terminal view and session clients
        mTermuxTerminalSessionActivityClient = new TermuxTerminalSessionActivityClient(this);
        mTermuxTerminalViewClient = new TermuxTerminalViewClient(this, mTermuxTerminalSessionActivityClient);

        // Set termux terminal view
        mTerminalView = findViewById(R.id.terminal_view);
        mTerminalView.setTerminalViewClient(mTermuxTerminalViewClient);

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onCreate();

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onCreate();
    }

    private void setTermuxSessionsListView() {
        ListView termuxSessionsListView = findViewById(R.id.terminal_sessions_list);
        mTermuxSessionListViewController = new TermuxSessionsListViewController(this, mTermuxService.getTermuxSessions());
        termuxSessionsListView.setAdapter(mTermuxSessionListViewController);
        termuxSessionsListView.setOnItemClickListener(mTermuxSessionListViewController);
        termuxSessionsListView.setOnItemLongClickListener(mTermuxSessionListViewController);
    }



    private void setTerminalToolbarView(Bundle savedInstanceState) {
        mTermuxTerminalExtraKeys = new TermuxTerminalExtraKeys(this, mTerminalView,
            mTermuxTerminalViewClient, mTermuxTerminalSessionActivityClient);

        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (mPreferences.shouldShowTerminalToolbar()) terminalToolbarViewPager.setVisibility(View.VISIBLE);

        ViewGroup.LayoutParams layoutParams = terminalToolbarViewPager.getLayoutParams();
        mTerminalToolbarDefaultHeight = layoutParams.height;

        setTerminalToolbarHeight();

        String savedTextInput = null;
        if (savedInstanceState != null)
            savedTextInput = savedInstanceState.getString(ARG_TERMINAL_TOOLBAR_TEXT_INPUT);

        terminalToolbarViewPager.setAdapter(new TerminalToolbarViewPager.PageAdapter(this, savedTextInput));
        terminalToolbarViewPager.addOnPageChangeListener(new TerminalToolbarViewPager.OnPageChangeListener(this, terminalToolbarViewPager));
    }

    private void setTerminalToolbarHeight() {
        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (terminalToolbarViewPager == null) return;

        ViewGroup.LayoutParams layoutParams = terminalToolbarViewPager.getLayoutParams();
        layoutParams.height = Math.round(mTerminalToolbarDefaultHeight *
            (mTermuxTerminalExtraKeys.getExtraKeysInfo() == null ? 0 : mTermuxTerminalExtraKeys.getExtraKeysInfo().getMatrix().length) *
            mProperties.getTerminalToolbarHeightScaleFactor());
        terminalToolbarViewPager.setLayoutParams(layoutParams);
    }

    public void toggleTerminalToolbar() {
        final ViewPager terminalToolbarViewPager = getTerminalToolbarViewPager();
        if (terminalToolbarViewPager == null) return;

        final boolean showNow = mPreferences.toogleShowTerminalToolbar();
        Logger.showToast(this, (showNow ? getString(R.string.msg_enabling_terminal_toolbar) : getString(R.string.msg_disabling_terminal_toolbar)), true);
        terminalToolbarViewPager.setVisibility(showNow ? View.VISIBLE : View.GONE);
        if (showNow && isTerminalToolbarTextInputViewSelected()) {
            // Focus the text input view if just revealed.
            findViewById(R.id.terminal_toolbar_text_input).requestFocus();
        }
    }

    private void saveTerminalToolbarTextInput(Bundle savedInstanceState) {
        if (savedInstanceState == null) return;

        final EditText textInputView = findViewById(R.id.terminal_toolbar_text_input);
        if (textInputView != null) {
            String textInput = textInputView.getText().toString();
            if (!textInput.isEmpty()) savedInstanceState.putString(ARG_TERMINAL_TOOLBAR_TEXT_INPUT, textInput);
        }
    }



    private void setSettingsButtonView() {
        ImageButton settingsButton = findViewById(R.id.settings_button);
        settingsButton.setOnClickListener(v -> {
            ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class));
        });
    }

    private void setNewSessionButtonView() {
        View newSessionButton = findViewById(R.id.new_session_button);
        newSessionButton.setOnClickListener(v -> mTermuxTerminalSessionActivityClient.addNewSession(false, null));
        newSessionButton.setOnLongClickListener(v -> {
            TextInputDialogUtils.textInput(TermuxActivity.this, R.string.title_create_named_session, null,
                R.string.action_create_named_session_confirm, text -> mTermuxTerminalSessionActivityClient.addNewSession(false, text),
                R.string.action_new_session_failsafe, text -> mTermuxTerminalSessionActivityClient.addNewSession(true, text),
                -1, null, null);
            return true;
        });
    }

    private void setToggleKeyboardView() {
        findViewById(R.id.toggle_keyboard_button).setOnClickListener(v -> {
            mTermuxTerminalViewClient.onToggleSoftKeyboardRequest();
            getDrawer().closeDrawers();
        });

        findViewById(R.id.toggle_keyboard_button).setOnLongClickListener(v -> {
            toggleTerminalToolbar();
            return true;
        });
    }





    @SuppressLint("RtlHardcoded")
    @Override
    public void onBackPressed() {
        if (getDrawer().isDrawerOpen(Gravity.LEFT)) {
            getDrawer().closeDrawers();
        } else {
            finishActivityIfNotFinishing();
        }
    }

    public void finishActivityIfNotFinishing() {
        // prevent duplicate calls to finish() if called from multiple places
        if (!TermuxActivity.this.isFinishing()) {
            finish();
        }
    }

    /** Show a toast and dismiss the last one if still visible. */
    public void showToast(String text, boolean longDuration) {
        if (text == null || text.isEmpty()) return;
        if (mLastToast != null) mLastToast.cancel();
        mLastToast = Toast.makeText(TermuxActivity.this, text, longDuration ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT);
        mLastToast.setGravity(Gravity.TOP, 0, 0);
        mLastToast.show();
    }



    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
        TerminalSession currentSession = getCurrentSession();
        if (currentSession == null) return;

        boolean autoFillEnabled = mTerminalView.isAutoFillEnabled();

        menu.add(Menu.NONE, CONTEXT_MENU_SELECT_URL_ID, Menu.NONE, R.string.action_select_url);
        menu.add(Menu.NONE, CONTEXT_MENU_SHARE_TRANSCRIPT_ID, Menu.NONE, R.string.action_share_transcript);
        if (!DataUtils.isNullOrEmpty(mTerminalView.getStoredSelectedText()))
            menu.add(Menu.NONE, CONTEXT_MENU_SHARE_SELECTED_TEXT, Menu.NONE, R.string.action_share_selected_text);
        if (autoFillEnabled)
            menu.add(Menu.NONE, CONTEXT_MENU_AUTOFILL_USERNAME, Menu.NONE, R.string.action_autofill_username);
        if (autoFillEnabled)
            menu.add(Menu.NONE, CONTEXT_MENU_AUTOFILL_PASSWORD, Menu.NONE, R.string.action_autofill_password);
        menu.add(Menu.NONE, CONTEXT_MENU_RESET_TERMINAL_ID, Menu.NONE, R.string.action_reset_terminal);
        menu.add(Menu.NONE, CONTEXT_MENU_KILL_PROCESS_ID, Menu.NONE, getResources().getString(R.string.action_kill_process, getCurrentSession().getPid())).setEnabled(currentSession.isRunning());
        menu.add(Menu.NONE, CONTEXT_MENU_STYLING_ID, Menu.NONE, R.string.action_style_terminal);
        menu.add(Menu.NONE, CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON, Menu.NONE, R.string.action_toggle_keep_screen_on).setCheckable(true).setChecked(mPreferences.shouldKeepScreenOn());
        menu.add(Menu.NONE, CONTEXT_MENU_HELP_ID, Menu.NONE, R.string.action_open_help);
        menu.add(Menu.NONE, CONTEXT_MENU_SETTINGS_ID, Menu.NONE, R.string.action_open_settings);
        menu.add(Menu.NONE, CONTEXT_MENU_REPORT_ID, Menu.NONE, R.string.action_report_issue);
    }

    /** Hook system menu to show context menu instead. */
    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        mTerminalView.showContextMenu();
        return false;
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        TerminalSession session = getCurrentSession();

        switch (item.getItemId()) {
            case CONTEXT_MENU_SELECT_URL_ID:
                mTermuxTerminalViewClient.showUrlSelection();
                return true;
            case CONTEXT_MENU_SHARE_TRANSCRIPT_ID:
                mTermuxTerminalViewClient.shareSessionTranscript();
                return true;
            case CONTEXT_MENU_SHARE_SELECTED_TEXT:
                mTermuxTerminalViewClient.shareSelectedText();
                return true;
            case CONTEXT_MENU_AUTOFILL_USERNAME:
                mTerminalView.requestAutoFillUsername();
                return true;
            case CONTEXT_MENU_AUTOFILL_PASSWORD:
                mTerminalView.requestAutoFillPassword();
                return true;
            case CONTEXT_MENU_RESET_TERMINAL_ID:
                onResetTerminalSession(session);
                return true;
            case CONTEXT_MENU_KILL_PROCESS_ID:
                showKillSessionDialog(session);
                return true;
            case CONTEXT_MENU_STYLING_ID:
                showStylingDialog();
                return true;
            case CONTEXT_MENU_TOGGLE_KEEP_SCREEN_ON:
                toggleKeepScreenOn();
                return true;
            case CONTEXT_MENU_HELP_ID:
                ActivityUtils.startActivity(this, new Intent(this, HelpActivity.class));
                return true;
            case CONTEXT_MENU_SETTINGS_ID:
                ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class));
                return true;
            case CONTEXT_MENU_REPORT_ID:
                mTermuxTerminalViewClient.reportIssueFromTranscript();
                return true;
            default:
                return super.onContextItemSelected(item);
        }
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
        super.onContextMenuClosed(menu);
        // onContextMenuClosed() is triggered twice if back button is pressed to dismiss instead of tap for some reason
        mTerminalView.onContextMenuClosed(menu);
    }

    private void showKillSessionDialog(TerminalSession session) {
        if (session == null) return;

        final AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setIcon(android.R.drawable.ic_dialog_alert);
        b.setMessage(R.string.title_confirm_kill_process);
        b.setPositiveButton(android.R.string.yes, (dialog, id) -> {
            dialog.dismiss();
            session.finishIfRunning();
        });
        b.setNegativeButton(android.R.string.no, null);
        b.show();
    }

    private void onResetTerminalSession(TerminalSession session) {
        if (session != null) {
            session.reset();
            showToast(getResources().getString(R.string.msg_terminal_reset), true);

            if (mTermuxTerminalSessionActivityClient != null)
                mTermuxTerminalSessionActivityClient.onResetTerminalSession();
        }
    }

    private void showStylingDialog() {
        Intent stylingIntent = new Intent();
        stylingIntent.setClassName(TermuxConstants.TERMUX_STYLING_PACKAGE_NAME, TermuxConstants.TERMUX_STYLING_APP.TERMUX_STYLING_ACTIVITY_NAME);
        try {
            startActivity(stylingIntent);
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            // The startActivity() call is not documented to throw IllegalArgumentException.
            // However, crash reporting shows that it sometimes does, so catch it here.
            new AlertDialog.Builder(this).setMessage(getString(R.string.error_styling_not_installed))
                .setPositiveButton(R.string.action_styling_install,
                    (dialog, which) -> ActivityUtils.startActivity(this, new Intent(Intent.ACTION_VIEW, Uri.parse(TermuxConstants.TERMUX_STYLING_FDROID_PACKAGE_URL))))
                .setNegativeButton(android.R.string.cancel, null).show();
        }
    }
    private void toggleKeepScreenOn() {
        if (mTerminalView.getKeepScreenOn()) {
            mTerminalView.setKeepScreenOn(false);
            mPreferences.setKeepScreenOn(false);
        } else {
            mTerminalView.setKeepScreenOn(true);
            mPreferences.setKeepScreenOn(true);
        }
    }



    /**
     * For processes to access primary external storage (/sdcard, /storage/emulated/0, ~/storage/shared),
     * termux needs to be granted legacy WRITE_EXTERNAL_STORAGE or MANAGE_EXTERNAL_STORAGE permissions
     * if targeting targetSdkVersion 30 (android 11) and running on sdk 30 (android 11) and higher.
     */
    public void requestStoragePermission(boolean isPermissionCallback) {
        new Thread() {
            @Override
            public void run() {
                // Do not ask for permission again
                int requestCode = isPermissionCallback ? -1 : PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION;

                // If permission is granted, then also setup storage symlinks.
                if(PermissionUtils.checkAndRequestLegacyOrManageExternalStoragePermission(
                    TermuxActivity.this, requestCode, !isPermissionCallback)) {
                    if (isPermissionCallback)
                        Logger.logInfoAndShowToast(TermuxActivity.this, LOG_TAG,
                            getString(com.termux.shared.R.string.msg_storage_permission_granted_on_request));

                    TermuxInstaller.setupStorageSymlinks(TermuxActivity.this);
                } else {
                    if (isPermissionCallback)
                        Logger.logInfoAndShowToast(TermuxActivity.this, LOG_TAG,
                            getString(com.termux.shared.R.string.msg_storage_permission_not_granted_on_request));
                }
            }
        }.start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Logger.logVerbose(LOG_TAG, "onActivityResult: requestCode: " + requestCode + ", resultCode: "  + resultCode + ", data: "  + IntentUtils.getIntentString(data));
        if (requestCode == PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION) {
            requestStoragePermission(true);
        } else if (requestCode == REQUEST_SSH_MANAGER && resultCode == RESULT_OK && data != null) {
            String bookmarkId = data.getStringExtra(SshManagerActivity.EXTRA_BOOKMARK_ID);
            if (bookmarkId != null) {
                SshBookmark bm = findBookmarkById(bookmarkId);
                if (bm != null && mTermuxTerminalSessionActivityClient != null) {
                    mTermuxTerminalSessionActivityClient.addSshSession(bm);
                }
            }
        }
    }

    @Nullable
    private SshBookmark findBookmarkById(String id) {
        for (SshBookmark bm : mSshBookmarkManager.getAll()) {
            if (id.equals(bm.id)) return bm;
        }
        return null;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Logger.logVerbose(LOG_TAG, "onRequestPermissionsResult: requestCode: " + requestCode + ", permissions: "  + Arrays.toString(permissions) + ", grantResults: "  + Arrays.toString(grantResults));
        if (requestCode == PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION) {
            requestStoragePermission(true);
        }
    }



    public int getNavBarHeight() {
        return mNavBarHeight;
    }

    public TermuxActivityRootView getTermuxActivityRootView() {
        return mTermuxActivityRootView;
    }

    public View getTermuxActivityBottomSpaceView() {
        return mTermuxActivityBottomSpaceView;
    }

    public ExtraKeysView getExtraKeysView() {
        return mExtraKeysView;
    }

    public TermuxTerminalExtraKeys getTermuxTerminalExtraKeys() {
        return mTermuxTerminalExtraKeys;
    }

    public void setExtraKeysView(ExtraKeysView extraKeysView) {
        mExtraKeysView = extraKeysView;
    }

    public DrawerLayout getDrawer() {
        return (DrawerLayout) findViewById(R.id.drawer_layout);
    }


    public ViewPager getTerminalToolbarViewPager() {
        return (ViewPager) findViewById(R.id.terminal_toolbar_view_pager);
    }

    public float getTerminalToolbarDefaultHeight() {
        return mTerminalToolbarDefaultHeight;
    }

    public boolean isTerminalViewSelected() {
        return getTerminalToolbarViewPager().getCurrentItem() == 0;
    }

    public boolean isTerminalToolbarTextInputViewSelected() {
        return getTerminalToolbarViewPager().getCurrentItem() == 1;
    }


    public void termuxSessionListNotifyUpdated() {
        mTermuxSessionListViewController.notifyDataSetChanged();
    }

    public boolean isVisible() {
        return mIsVisible;
    }

    public boolean isOnResumeAfterOnCreate() {
        return mIsOnResumeAfterOnCreate;
    }

    public boolean isActivityRecreated() {
        return mIsActivityRecreated;
    }



    public TermuxService getTermuxService() {
        return mTermuxService;
    }

    public TerminalView getTerminalView() {
        return mTerminalView;
    }

    public TermuxTerminalViewClient getTermuxTerminalViewClient() {
        return mTermuxTerminalViewClient;
    }

    public TermuxTerminalSessionActivityClient getTermuxTerminalSessionClient() {
        return mTermuxTerminalSessionActivityClient;
    }

    @Nullable
    public TerminalSession getCurrentSession() {
        if (mTerminalView != null)
            return mTerminalView.getCurrentSession();
        else
            return null;
    }

    public TermuxAppSharedPreferences getPreferences() {
        return mPreferences;
    }

    public TermuxAppSharedProperties getProperties() {
        return mProperties;
    }




    // -----------------------------------------------------------------------
    // SSH auto-install
    // -----------------------------------------------------------------------

    /**
     * If openssh is not yet installed, write the pkg install command into the current
     * terminal session so the user sees the progress directly. Runs once per fresh bootstrap.
     */
    private void maybeAutoInstallSsh() {
        java.io.File sshBin = new java.io.File(
            com.termux.shared.termux.TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/ssh");
        if (sshBin.exists()) return; // already installed — nothing to do

        // Give the shell ~800 ms to initialize before writing the command.
        mTerminalView.postDelayed(() -> {
            TerminalSession session = getCurrentSession();
            if (session != null && session.isRunning()) {
                showToast("Instalando openssh…", false);
                session.write("pkg install -y openssh 2>&1 && echo '✓ openssh instalado'\r");
            }
        }, 800);
    }

    // -----------------------------------------------------------------------
    // SSH Bookmarks
    // -----------------------------------------------------------------------

    private void setSshManagerButton() {
        updateSshManagerButton();
    }

    /** Called when the user launches Claude or Codex in a session. */
    public void markEnteringAiTool(TerminalSession session) {
        mAiToolSessions.add(session);
        reloadExtraKeys(true);
        updateSshManagerButton();
        // Hide the AI floating buttons while already inside an AI tool
        java.util.Set<String> tools = mSessionAiTools.get(session);
        applyAiButtonVisibility(tools != null ? tools : java.util.Collections.emptySet());
    }

    /** Called when the user exits Claude or Codex (via CC or the exit button). */
    public void markExitingAiTool(TerminalSession session) {
        mAiToolSessions.remove(session);
        reloadExtraKeys(false);
        updateSshManagerButton();
        java.util.Set<String> tools = mSessionAiTools.get(session);
        applyAiButtonVisibility(tools != null ? tools : java.util.Collections.emptySet());
    }

    /** Switch the extra keys bar between normal and AI-reduced layouts. */
    private void reloadExtraKeys(boolean aiMode) {
        if (mTermuxTerminalExtraKeys == null || mExtraKeysView == null) return;
        mTermuxTerminalExtraKeys.setExtraKeysForAiMode(aiMode);
        mExtraKeysView.reload(mTermuxTerminalExtraKeys.getExtraKeysInfo(),
            getTerminalToolbarDefaultHeight());
    }

    /** Mark a session as SSH so the button switches to logout mode. */
    public void markAsSshSession(TerminalSession session) {
        mSshSessions.add(session);
        if (session == getCurrentSession()) updateSshManagerButton();
    }

    /** Toggle between SSH-manager, SSH-logout, and AI-exit based on the current session. */
    public void updateSshManagerButton() {
        ImageButton btn = findViewById(R.id.ssh_manager_button);
        if (btn == null) return;
        TerminalSession s = getCurrentSession();
        boolean inAi  = s != null && mAiToolSessions.contains(s);
        boolean inSsh = s != null && mSshSessions.contains(s);

        if (inAi) {
            // Inside Claude/Codex → button exits the AI tool with double Ctrl+C
            btn.setImageResource(R.drawable.ic_logout);
            btn.setOnClickListener(v -> {
                TerminalSession cur = getCurrentSession();
                if (cur != null && cur.isRunning()) {
                    cur.write("\u0003\u0003");
                    getTerminalView().postDelayed(() -> {
                        if (cur.isRunning()) cur.write("clear\r");
                    }, 400);
                }
                markExitingAiTool(cur);
            });
        } else if (inSsh) {
            // In SSH but not AI → button exits the SSH session
            btn.setImageResource(R.drawable.ic_logout);
            btn.setOnClickListener(v -> {
                TerminalSession cur = getCurrentSession();
                if (cur != null && cur.isRunning()) cur.write("exit\r");
            });
        } else {
            // Normal → button opens the SSH connections manager
            btn.setImageResource(R.drawable.ic_ssh);
            btn.setOnClickListener(v ->
                startActivityForResult(new Intent(this, SshManagerActivity.class), REQUEST_SSH_MANAGER));
        }
    }

    private void setSessionsDrawerButton() {
        ImageButton btn = findViewById(R.id.sessions_drawer_button);
        if (btn == null) return;
        btn.setOnClickListener(v -> {
            DrawerLayout drawer = getDrawer();
            if (drawer != null) drawer.openDrawer(Gravity.LEFT);
        });
    }

    private void setAiFloatingButtons() {
        setupAiButton(R.id.claude_float_button,   "claude");
        setupAiButton(R.id.codex_float_button,    "codex");
        setupAiButton(R.id.opencode_float_button, "opencode");
    }

    private void setupAiButton(int viewId, String command) {
        ImageButton btn = findViewById(viewId);
        if (btn == null) return;
        btn.setVisibility(View.GONE); // hidden until detection confirms tool is present
        btn.setOnClickListener(v -> {
            TerminalSession session = getCurrentSession();
            if (session != null && session.isRunning()) {
                session.write(command + "\r");
                markEnteringAiTool(session);
            }
            // Show soft keyboard so the user can interact with the AI tool
            if (mTerminalView != null) {
                mTerminalView.requestFocus();
                android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(mTerminalView, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    /** Show or hide the extra keys toolbar (ESC, CTRL, etc. row). */
    public void setExtraKeysBarVisible(boolean visible) {
        ViewPager pager = getTerminalToolbarViewPager();
        if (pager == null) return;
        if (visible) {
            // Only restore if the user had it enabled in preferences
            if (mPreferences.shouldShowTerminalToolbar()) {
                pager.setVisibility(View.VISIBLE);
            }
        } else {
            pager.setVisibility(View.GONE);
        }
    }

    /** Called from TermuxTerminalSessionActivityClient when remote AI tool detection completes. */
    public void onAiToolsDetected(TerminalSession session, java.util.Set<String> tools) {
        mSessionAiTools.put(session, tools);
        if (session == getCurrentSession()) {
            applyAiButtonVisibility(tools);
        }
    }

    /** Refresh floating AI buttons based on tools detected for the currently displayed session. */
    public void updateAiButtonsForCurrentSession() {
        TerminalSession s = getCurrentSession();
        java.util.Set<String> tools = s != null ? mSessionAiTools.get(s) : null;
        applyAiButtonVisibility(tools != null ? tools : java.util.Collections.emptySet());
        updateSshManagerButton();
        // Sync extra keys layout with AI tool state of the new session
        boolean inAi = s != null && mAiToolSessions.contains(s);
        reloadExtraKeys(inAi);
    }

    private void applyAiButtonVisibility(java.util.Set<String> tools) {
        TerminalSession s = getCurrentSession();
        boolean inAi = s != null && mAiToolSessions.contains(s);
        ImageButton claudeBtn   = findViewById(R.id.claude_float_button);
        ImageButton codexBtn    = findViewById(R.id.codex_float_button);
        ImageButton opencodeBtn = findViewById(R.id.opencode_float_button);
        // Hide AI buttons while already inside an AI tool
        if (claudeBtn   != null) claudeBtn.setVisibility(!inAi && tools.contains("claude")     ? View.VISIBLE : View.GONE);
        if (codexBtn    != null) codexBtn.setVisibility(!inAi && tools.contains("codex")       ? View.VISIBLE : View.GONE);
        if (opencodeBtn != null) opencodeBtn.setVisibility(!inAi && tools.contains("opencode") ? View.VISIBLE : View.GONE);
    }

    /** Remove AI tool data and SSH marker for a session that has ended. */
    public void cleanupAiSession(TerminalSession session) {
        mSessionAiTools.remove(session);
        mSshSessions.remove(session);
        mAiToolSessions.remove(session);
    }

    // -----------------------------------------------------------------------
    // Quick-phrase bar
    // -----------------------------------------------------------------------

    /** ID of the currently selected quick phrase (null = none). */
    private String mCurrentMacroId;

    /** Wire up the phrase bar buttons. */
    private void setupPhraseBar() {
        java.util.List<com.termux.app.terminal.io.TextMacro> macros = mTextMacroManager.getAll();
        if (!macros.isEmpty()) mCurrentMacroId = macros.get(0).id;

        android.widget.Button phraseBtn = findViewById(R.id.phrase_current_button);
        ImageButton selectorBtn = findViewById(R.id.phrase_selector_button);

        refreshPhraseButton(phraseBtn);
        if (phraseBtn != null) phraseBtn.setOnClickListener(v -> sendCurrentPhrase());
        if (selectorBtn != null) selectorBtn.setOnClickListener(v -> showPhraseSelectorPopup());
    }

    /** Send the currently selected phrase to the active session. */
    private void sendCurrentPhrase() {
        if (mCurrentMacroId == null) return;
        for (com.termux.app.terminal.io.TextMacro m : mTextMacroManager.getAll()) {
            if (m.id.equals(mCurrentMacroId)) {
                TerminalSession s = getCurrentSession();
                if (s != null && s.isRunning())
                    s.write(m.text + (m.sendEnter ? "\n" : ""));
                return;
            }
        }
    }

    /** Update the phrase bar button label to match the current macro. */
    private void refreshPhraseButton(android.widget.Button btn) {
        if (btn == null) btn = findViewById(R.id.phrase_current_button);
        if (btn == null) return;
        java.util.List<com.termux.app.terminal.io.TextMacro> macros = mTextMacroManager.getAll();
        if (macros.isEmpty()) { btn.setText("—"); return; }
        if (mCurrentMacroId != null) {
            for (com.termux.app.terminal.io.TextMacro m : macros) {
                if (m.id.equals(mCurrentMacroId)) {
                    btn.setText(m.label.isEmpty() ? m.text : m.label);
                    return;
                }
            }
        }
        com.termux.app.terminal.io.TextMacro first = macros.get(0);
        mCurrentMacroId = first.id;
        btn.setText(first.label.isEmpty() ? first.text : first.label);
    }

    /** Toggle the quick-phrase bar on/off. Called from the PHRASES extra key. */
    public void togglePhraseBar() {
        View bar = findViewById(R.id.phrase_bar);
        if (bar == null) return;
        bar.setVisibility(bar.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
    }

    /** Show a popup listing all saved phrases with select/delete/add actions. */
    @SuppressLint("SetTextI18n")
    private void showPhraseSelectorPopup() {
        float dp = getResources().getDisplayMetrics().density;
        int pad8 = (int) (8 * dp);

        android.widget.LinearLayout root = new android.widget.LinearLayout(this);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        root.setPadding(pad8, pad8, pad8, pad8);

        android.widget.LinearLayout listContainer = new android.widget.LinearLayout(this);
        listContainer.setOrientation(android.widget.LinearLayout.VERTICAL);

        // Thin divider
        View divider = new View(this);
        divider.setBackgroundColor(0x33FFFFFF);
        android.widget.LinearLayout.LayoutParams divP = new android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 1);
        divP.topMargin = pad8;
        divP.bottomMargin = (int) (4 * dp);
        divider.setLayoutParams(divP);

        // Add-new row
        android.widget.LinearLayout addRow = new android.widget.LinearLayout(this);
        addRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);

        EditText newPhraseInput = new EditText(this);
        newPhraseInput.setHint("Agregar frase...");
        newPhraseInput.setSingleLine(true);
        newPhraseInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        newPhraseInput.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
            0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton addBtn = new ImageButton(this);
        addBtn.setImageResource(android.R.drawable.ic_input_add);
        addBtn.setBackground(null);
        android.widget.LinearLayout.LayoutParams addBtnP = new android.widget.LinearLayout.LayoutParams(
            (int) (36 * dp), (int) (36 * dp));
        addBtnP.setMarginStart((int) (4 * dp));
        addBtn.setLayoutParams(addBtnP);

        addRow.addView(newPhraseInput);
        addRow.addView(addBtn);

        root.addView(listContainer);
        root.addView(divider);
        root.addView(addRow);

        android.widget.ScrollView scrollView = new android.widget.ScrollView(this);
        scrollView.addView(root);

        android.app.AlertDialog[] dialogRef = new android.app.AlertDialog[1];
        dialogRef[0] = new android.app.AlertDialog.Builder(this)
            .setTitle("Frases rápidas")
            .setView(scrollView)
            .create();

        final Runnable[] refresh = {null};
        refresh[0] = () -> {
            listContainer.removeAllViews();
            for (com.termux.app.terminal.io.TextMacro m : mTextMacroManager.getAll()) {
                android.widget.LinearLayout row = new android.widget.LinearLayout(this);
                row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);

                android.widget.Button phraseBtn = new android.widget.Button(this);
                phraseBtn.setText(m.label.isEmpty() ? m.text : m.label);
                phraseBtn.setTextSize(13);
                phraseBtn.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                if (m.id.equals(mCurrentMacroId)) phraseBtn.setTextColor(0xFF4CAF50);
                phraseBtn.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                    0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                phraseBtn.setOnClickListener(v -> {
                    mCurrentMacroId = m.id;
                    refreshPhraseButton(null);
                    if (dialogRef[0] != null) dialogRef[0].dismiss();
                });

                ImageButton delBtn = new ImageButton(this);
                delBtn.setImageResource(android.R.drawable.ic_menu_delete);
                delBtn.setBackground(null);
                delBtn.setOnClickListener(v -> {
                    mTextMacroManager.delete(m.id);
                    if (m.id.equals(mCurrentMacroId)) {
                        java.util.List<com.termux.app.terminal.io.TextMacro> rem = mTextMacroManager.getAll();
                        mCurrentMacroId = rem.isEmpty() ? null : rem.get(0).id;
                        refreshPhraseButton(null);
                    }
                    refresh[0].run();
                });

                row.addView(phraseBtn);
                row.addView(delBtn);
                listContainer.addView(row);
            }
        };
        refresh[0].run();

        addBtn.setOnClickListener(v -> {
            String text = newPhraseInput.getText().toString().trim();
            if (text.isEmpty()) return;
            com.termux.app.terminal.io.TextMacro m = new com.termux.app.terminal.io.TextMacro(null, text, text, true);
            mTextMacroManager.save(m);
            newPhraseInput.setText("");
            refresh[0].run();
        });

        dialogRef[0].show();
    }

    // -----------------------------------------------------------------------
    // Local AI text optimizer (Gemma via MediaPipe, requires API 29+)
    // -----------------------------------------------------------------------

    private com.termux.app.ai.LocalLlmHelper mLocalLlmHelper;
    /** Download ID returned by DownloadManager while model is downloading (-1 = none). */
    private long mModelDownloadId = -1;

    private void setupLocalLlm() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return;
        mLocalLlmHelper = new com.termux.app.ai.LocalLlmHelper(this);
    }

    public com.termux.app.ai.LocalLlmHelper getLocalLlmHelper() {
        return mLocalLlmHelper;
    }

    /**
     * Entry point called from the AIOPT extra key.
     * Routes to download prompt if model is missing, otherwise opens the optimize dialog.
     */
    public void showAiOptimizeDialog() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            Toast.makeText(this, "Requiere Android 10+", Toast.LENGTH_SHORT).show();
            return;
        }
        if (mLocalLlmHelper == null) {
            Toast.makeText(this, "IA local no disponible", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!mLocalLlmHelper.isModelDownloaded()) {
            showModelDownloadPrompt();
        } else {
            openOptimizePanel();
        }
    }

    private static final String PREF_HF_TOKEN = "hf_token";

    private String getSavedHfToken() {
        return getSharedPreferences("ai_prefs", MODE_PRIVATE)
            .getString(PREF_HF_TOKEN, "");
    }

    private void saveHfToken(String token) {
        getSharedPreferences("ai_prefs", MODE_PRIVATE)
            .edit().putString(PREF_HF_TOKEN, token.trim()).apply();
    }

    /** Ask the user to confirm download; collect HuggingFace token if needed. */
    @android.annotation.SuppressLint("SetTextI18n")
    private void showModelDownloadPrompt() {
        float dp = getResources().getDisplayMetrics().density;
        int p16 = (int) (16 * dp);
        int p8  = (int) (8 * dp);

        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setPadding(p16, p16, p16, p8);

        android.widget.TextView info = new android.widget.TextView(this);
        info.setText(
            "Para optimizar texto se necesita el modelo Gemma (~529 MB).\n\n" +
            "El modelo requiere un token de HuggingFace gratuito:\n" +
            "1. Ve a huggingface.co → Settings → Access Tokens\n" +
            "2. Acepta la licencia en: huggingface.co/litert-community/Gemma3-1B-IT\n" +
            "3. Pega tu token abajo:");
        info.setPadding(0, 0, 0, p8);
        layout.addView(info);

        EditText tokenEdit = new EditText(this);
        tokenEdit.setHint("hf_xxxxxxxxxxxxxxxx");
        tokenEdit.setSingleLine(true);
        tokenEdit.setText(getSavedHfToken());
        tokenEdit.setPadding(p8, p8, p8, p8);
        tokenEdit.setBackgroundColor(0x1AFFFFFF);
        layout.addView(tokenEdit);

        new android.app.AlertDialog.Builder(this)
            .setTitle("Descargar modelo de IA")
            .setView(layout)
            .setPositiveButton("Descargar", (d, w) -> {
                String token = tokenEdit.getText().toString().trim();
                saveHfToken(token);
                startModelDownload(token);
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void startModelDownload(String hfToken) {
        if (mModelDownloadId != -1) {
            Toast.makeText(this, "Descarga ya en progreso…", Toast.LENGTH_SHORT).show();
            return;
        }
        android.app.DownloadManager dm =
            (android.app.DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (dm == null) return;
        mModelDownloadId = mLocalLlmHelper.startDownload(dm, hfToken);
        showModelDownloadProgressDialog(dm);
    }

    /** Shows a real-time progress dialog while the model is downloading. */
    @android.annotation.SuppressLint("SetTextI18n")
    private void showModelDownloadProgressDialog(android.app.DownloadManager dm) {
        float dp = getResources().getDisplayMetrics().density;
        int p16 = (int) (16 * dp);
        int p8  = (int) (8 * dp);

        android.widget.LinearLayout layout = new android.widget.LinearLayout(this);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.setPadding(p16, p16, p16, p8);

        android.widget.TextView statusText = new android.widget.TextView(this);
        statusText.setText("Iniciando descarga…");
        statusText.setPadding(0, 0, 0, p8);
        layout.addView(statusText);

        android.widget.ProgressBar progressBar = new android.widget.ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        android.widget.LinearLayout.LayoutParams pbLP =
            new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, (int)(8 * dp));
        pbLP.bottomMargin = p8;
        progressBar.setLayoutParams(pbLP);
        layout.addView(progressBar);

        android.app.AlertDialog progressDialog = new android.app.AlertDialog.Builder(this)
            .setTitle("Descargando modelo Gemma")
            .setView(layout)
            .setNegativeButton("Cancelar", (d, w) -> {
                dm.remove(mModelDownloadId);
                mModelDownloadId = -1;
            })
            .setCancelable(false)
            .create();
        progressDialog.show();

        android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable pollRunnable = new Runnable() {
            @Override
            public void run() {
                if (mModelDownloadId == -1 || !progressDialog.isShowing()) return;

                android.app.DownloadManager.Query query = new android.app.DownloadManager.Query();
                query.setFilterById(mModelDownloadId);
                try (android.database.Cursor cursor = dm.query(query)) {
                    if (cursor != null && cursor.moveToFirst()) {
                        int statusCol = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_STATUS);
                        int status = statusCol >= 0 ? cursor.getInt(statusCol) : -1;

                        if (status == android.app.DownloadManager.STATUS_RUNNING ||
                            status == android.app.DownloadManager.STATUS_PAUSED) {
                            int bytesDownCol = cursor.getColumnIndex(
                                android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
                            int bytesTotalCol = cursor.getColumnIndex(
                                android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
                            long downloaded = bytesDownCol >= 0 ? cursor.getLong(bytesDownCol) : 0;
                            long total      = bytesTotalCol >= 0 ? cursor.getLong(bytesTotalCol) : 0;

                            if (total > 0) {
                                int pct = (int) (downloaded * 100L / total);
                                progressBar.setProgress(pct);
                                long dlMB    = downloaded / (1024 * 1024);
                                long totalMB = total      / (1024 * 1024);
                                statusText.setText(dlMB + " MB / " + totalMB + " MB  (" + pct + "%)");
                            } else {
                                progressBar.setIndeterminate(true);
                                statusText.setText("Conectando…");
                            }
                            handler.postDelayed(this, 1000);

                        } else if (status == android.app.DownloadManager.STATUS_SUCCESSFUL) {
                            progressDialog.dismiss();
                            mModelDownloadId = -1;
                            Toast.makeText(TermuxActivity.this,
                                "Modelo descargado. Ya puedes usar ✦ Optimizar.",
                                Toast.LENGTH_LONG).show();

                        } else if (status == android.app.DownloadManager.STATUS_FAILED) {
                            progressDialog.dismiss();
                            mModelDownloadId = -1;
                            int reasonCol = cursor.getColumnIndex(
                                android.app.DownloadManager.COLUMN_REASON);
                            int reason = reasonCol >= 0 ? cursor.getInt(reasonCol) : 0;
                            Toast.makeText(TermuxActivity.this,
                                "Descarga fallida (código " + reason + "). Intenta de nuevo.",
                                Toast.LENGTH_LONG).show();
                        } else {
                            // Pending or unknown — keep polling
                            statusText.setText("Esperando conexión…");
                            handler.postDelayed(this, 1000);
                        }
                    } else {
                        // Download cancelled externally
                        progressDialog.dismiss();
                        mModelDownloadId = -1;
                    }
                }
            }
        };
        handler.postDelayed(pollRunnable, 1000);
    }

    /**
     * Opens the text-optimization dialog.
     * If the model is not yet initialized in memory, initializes it first (with a spinner).
     */
    @android.annotation.SuppressLint("SetTextI18n")
    private void openOptimizePanel() {
        float dp = getResources().getDisplayMetrics().density;
        int p16 = (int) (16 * dp);
        int p8  = (int) (8 * dp);

        // ── Root layout ──────────────────────────────────────────────────────
        android.widget.LinearLayout root = new android.widget.LinearLayout(this);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        root.setPadding(p16, p8, p16, p8);

        // Input label row (label + clear button)
        android.widget.LinearLayout inputLabelRow = new android.widget.LinearLayout(this);
        inputLabelRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        inputLabelRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        inputLabelRow.setPadding(0, 0, 0, (int)(4*dp));

        android.widget.TextView inputLabel = new android.widget.TextView(this);
        inputLabel.setText("Escribe tu texto:");
        inputLabel.setTextSize(12);
        inputLabel.setTextColor(0x99FFFFFF);
        android.widget.LinearLayout.LayoutParams labelLP =
            new android.widget.LinearLayout.LayoutParams(
                0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        inputLabel.setLayoutParams(labelLP);
        inputLabelRow.addView(inputLabel);

        android.widget.Button clearBtn = new android.widget.Button(this);
        clearBtn.setText("✕ Borrar");
        clearBtn.setTextSize(11);
        clearBtn.setAllCaps(false);
        clearBtn.setBackgroundColor(0x00000000);
        clearBtn.setTextColor(0xCCFFFFFF);
        clearBtn.setPadding(p8, 0, p8, 0);
        clearBtn.setMinHeight(0);
        clearBtn.setMinimumHeight(0);
        inputLabelRow.addView(clearBtn);

        root.addView(inputLabelRow);

        // Input field
        EditText inputEdit = new EditText(this);
        inputEdit.setHint("Escribe en español u otro idioma…");
        inputEdit.setMinLines(3);
        inputEdit.setMaxLines(6);
        inputEdit.setGravity(android.view.Gravity.TOP);
        inputEdit.setBackgroundColor(0x1AFFFFFF);
        inputEdit.setPadding(p8, p8, p8, p8);
        android.widget.LinearLayout.LayoutParams inputLP =
            new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        inputLP.bottomMargin = p8;
        inputEdit.setLayoutParams(inputLP);
        root.addView(inputEdit);

        // Clear input when the "✕ Borrar" button is tapped
        clearBtn.setOnClickListener(v -> inputEdit.setText(""));

        // Optimize button
        android.widget.Button optimizeBtn = new android.widget.Button(this);
        optimizeBtn.setText("✦  Optimizar con Gemma");
        android.widget.LinearLayout.LayoutParams optLP =
            new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        optLP.bottomMargin = p8;
        optimizeBtn.setLayoutParams(optLP);
        root.addView(optimizeBtn);

        // Progress bar
        android.widget.ProgressBar progress = new android.widget.ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        android.widget.LinearLayout.LayoutParams pbLP =
            new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, (int)(4*dp));
        pbLP.bottomMargin = p8;
        progress.setLayoutParams(pbLP);
        root.addView(progress);

        // Result label
        android.widget.TextView resultLabel = new android.widget.TextView(this);
        resultLabel.setText("Resultado (en inglés):");
        resultLabel.setTextSize(12);
        resultLabel.setTextColor(0x99FFFFFF);
        resultLabel.setVisibility(View.GONE);
        resultLabel.setPadding(0, 0, 0, (int)(4*dp));
        root.addView(resultLabel);

        // Result text (scrollable)
        android.widget.ScrollView resultScroll = new android.widget.ScrollView(this);
        resultScroll.setVisibility(View.GONE);
        android.widget.TextView resultView = new android.widget.TextView(this);
        resultView.setTextIsSelectable(true);
        resultView.setPadding(p8, p8, p8, p8);
        resultView.setBackgroundColor(0x1A00FF88);
        resultView.setTextColor(0xFF00FF88);
        resultView.setTextSize(13);
        android.widget.LinearLayout.LayoutParams rvLP =
            new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, (int)(80*dp));
        resultScroll.setLayoutParams(rvLP);
        resultScroll.addView(resultView);
        root.addView(resultScroll);

        // Bottom button row
        android.widget.LinearLayout btnRow = new android.widget.LinearLayout(this);
        btnRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        btnRow.setGravity(android.view.Gravity.END);
        android.widget.LinearLayout.LayoutParams rowLP =
            new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLP.topMargin = p8;
        btnRow.setLayoutParams(rowLP);

        android.widget.Button sendBtn = new android.widget.Button(this);
        sendBtn.setText("→ Enviar al terminal");
        sendBtn.setEnabled(false);
        btnRow.addView(sendBtn);
        root.addView(btnRow);

        // ── Build dialog ─────────────────────────────────────────────────────
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
            .setTitle("✦ Optimizar texto")
            .setView(root)
            .setNegativeButton("Cerrar", null)
            .create();
        if (dialog.getWindow() != null)
            dialog.getWindow().setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();

        // Holds the final optimized text to send
        String[] optimizedText = {""};

        // ── Optimize click ────────────────────────────────────────────────────
        optimizeBtn.setOnClickListener(v -> {
            String input = inputEdit.getText().toString().trim();
            if (input.isEmpty()) return;

            optimizeBtn.setEnabled(false);
            sendBtn.setEnabled(false);
            progress.setVisibility(View.VISIBLE);
            resultLabel.setVisibility(View.GONE);
            resultScroll.setVisibility(View.GONE);
            resultView.setText("");

            // If model not yet loaded in memory, initialize first then run
            if (!mLocalLlmHelper.isReady()) {
                new Thread(() -> {
                    try {
                        mLocalLlmHelper.initialize();
                        runOnUiThread(() -> runOptimize(
                            input, optimizedText, optimizeBtn, sendBtn,
                            progress, resultLabel, resultScroll, resultView));
                    } catch (Exception e) {
                        runOnUiThread(() -> {
                            progress.setVisibility(View.GONE);
                            optimizeBtn.setEnabled(true);
                            Toast.makeText(this,
                                "Error al cargar el modelo: " + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                        });
                    }
                }).start();
            } else {
                runOptimize(input, optimizedText, optimizeBtn, sendBtn,
                    progress, resultLabel, resultScroll, resultView);
            }
        });

        // ── Send click ────────────────────────────────────────────────────────
        sendBtn.setOnClickListener(v -> {
            String text = optimizedText[0];
            if (!text.isEmpty()) {
                TerminalSession session = getCurrentSession();
                if (session != null && session.isRunning()) session.write(text);
                dialog.dismiss();
            }
        });
    }

    /** Calls the local model and streams tokens into the result view. */
    @android.annotation.SuppressLint("SetTextI18n")
    private void runOptimize(String input, String[] optimizedText,
                             android.widget.Button optimizeBtn,
                             android.widget.Button sendBtn,
                             android.widget.ProgressBar progress,
                             android.widget.TextView resultLabel,
                             android.widget.ScrollView resultScroll,
                             android.widget.TextView resultView) {
        resultLabel.setVisibility(View.VISIBLE);
        resultScroll.setVisibility(View.VISIBLE);

        mLocalLlmHelper.optimizeAsync(input,
            /* onToken */ partial -> runOnUiThread(() -> resultView.setText(partial)),
            /* onDone  */ full -> runOnUiThread(() -> {
                String trimmed = full.trim();
                optimizedText[0] = trimmed;
                resultView.setText(trimmed);
                progress.setVisibility(View.GONE);
                optimizeBtn.setEnabled(true);
                sendBtn.setEnabled(true);
            }),
            /* onError */ err -> runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                optimizeBtn.setEnabled(true);
                Toast.makeText(this, "Error: " + err, Toast.LENGTH_LONG).show();
            })
        );
    }

    // -----------------------------------------------------------------------
    // Terminal themes
    // -----------------------------------------------------------------------

    private static final String PREF_SELECTED_THEME = "selected_terminal_theme";

    /** Immutable definition of a built-in terminal color scheme. */
    private static final class TermuxBuiltinTheme {
        final String name, background, foreground, cursor;
        final String[] palette; // color0 … color15
        TermuxBuiltinTheme(String name, String bg, String fg, String cur, String... palette) {
            this.name = name; this.background = bg; this.foreground = fg;
            this.cursor = cur; this.palette = palette;
        }
    }

    private static final TermuxBuiltinTheme[] BUILTIN_THEMES = {
        new TermuxBuiltinTheme("Dracula",
            "#282a36","#f8f8f2","#f8f8f2",
            "#000000","#ff5555","#50fa7b","#f1fa8c","#bd93f9","#ff79c6","#8be9fd","#bfbfbf",
            "#4d4d4d","#ff6e67","#5af78e","#f4f99d","#caa9fa","#ff92d0","#9aedfe","#e6e6e6"),
        new TermuxBuiltinTheme("One Dark",
            "#282c34","#abb2bf","#528bff",
            "#3f4451","#e06c75","#98c379","#e5c07b","#61afef","#c678dd","#56b6c2","#9da5b4",
            "#4b5263","#be5046","#98c379","#e5c07b","#61afef","#c678dd","#56b6c2","#abb2bf"),
        new TermuxBuiltinTheme("Nord",
            "#2e3440","#d8dee9","#d8dee9",
            "#3b4252","#bf616a","#a3be8c","#ebcb8b","#81a1c1","#b48ead","#88c0d0","#e5e9f0",
            "#4c566a","#bf616a","#a3be8c","#ebcb8b","#81a1c1","#b48ead","#8fbcbb","#eceff4"),
        new TermuxBuiltinTheme("Monokai",
            "#272822","#f8f8f2","#f8f8f2",
            "#272822","#f92672","#a6e22e","#f4bf75","#66d9e8","#ae81ff","#a1efe4","#f8f8f2",
            "#75715e","#f92672","#a6e22e","#f4bf75","#66d9e8","#ae81ff","#a1efe4","#f9f8f5"),
        new TermuxBuiltinTheme("Solarized Dark",
            "#002b36","#839496","#839496",
            "#073642","#dc322f","#859900","#b58900","#268bd2","#d33682","#2aa198","#eee8d5",
            "#002b36","#cb4b16","#586e75","#657b83","#839496","#6c71c4","#93a1a1","#fdf6e3"),
        new TermuxBuiltinTheme("Gruvbox Dark",
            "#282828","#ebdbb2","#ebdbb2",
            "#282828","#cc241d","#98971a","#d79921","#458588","#b16286","#689d6a","#a89984",
            "#928374","#fb4934","#b8bb26","#fabd2f","#83a598","#d3869b","#8ec07c","#ebdbb2"),
        new TermuxBuiltinTheme("Tokyo Night",
            "#1a1b26","#c0caf5","#c0caf5",
            "#15161e","#f7768e","#9ece6a","#e0af68","#7aa2f7","#bb9af7","#7dcfff","#a9b1d6",
            "#414868","#f7768e","#9ece6a","#e0af68","#7aa2f7","#bb9af7","#7dcfff","#c0caf5"),
        new TermuxBuiltinTheme("Material Dark",
            "#263238","#eeffff","#ffcc02",
            "#000000","#f07178","#c3e88d","#ffcb6b","#82aaff","#c792ea","#89ddff","#ffffff",
            "#546e7a","#f07178","#c3e88d","#ffcb6b","#82aaff","#c792ea","#89ddff","#ffffff"),
    };

    private void setThemePickerButton() {
        ImageButton btn = findViewById(R.id.theme_picker_button);
        if (btn != null) btn.setOnClickListener(v -> showThemePickerDialog());
    }

    private void showThemePickerDialog() {
        String currentTheme = getSharedPreferences("termux_ui", MODE_PRIVATE)
            .getString(PREF_SELECTED_THEME, "");

        final android.content.Context ctx = this;
        android.view.LayoutInflater inflater = android.view.LayoutInflater.from(ctx);

        android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return BUILTIN_THEMES.length; }
            @Override public Object getItem(int p) { return BUILTIN_THEMES[p]; }
            @Override public long getItemId(int p) { return p; }
            @Override public View getView(int position, View convert, ViewGroup parent) {
                if (convert == null)
                    convert = inflater.inflate(R.layout.item_theme_picker, parent, false);
                TermuxBuiltinTheme t = BUILTIN_THEMES[position];

                // Theme name
                ((android.widget.TextView) convert.findViewById(R.id.theme_name)).setText(t.name);

                // Color swatch: bg + 5 accent colors as equal vertical strips
                android.widget.LinearLayout swatch = convert.findViewById(R.id.theme_swatch);
                swatch.removeAllViews();
                int[] swatchColors = {
                    android.graphics.Color.parseColor(t.background),
                    android.graphics.Color.parseColor(t.palette[1]),  // red
                    android.graphics.Color.parseColor(t.palette[2]),  // green
                    android.graphics.Color.parseColor(t.palette[4]),  // blue
                    android.graphics.Color.parseColor(t.palette[5]),  // magenta
                    android.graphics.Color.parseColor(t.palette[3]),  // yellow
                };
                for (int c : swatchColors) {
                    View strip = new View(ctx);
                    strip.setBackgroundColor(c);
                    android.widget.LinearLayout.LayoutParams lp =
                        new android.widget.LinearLayout.LayoutParams(0,
                            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                    strip.setLayoutParams(lp);
                    swatch.addView(strip);
                }

                // Checkmark
                convert.findViewById(R.id.theme_check).setVisibility(
                    t.name.equals(currentTheme) ? View.VISIBLE : View.GONE);
                return convert;
            }
        };

        android.widget.ListView list = new android.widget.ListView(this);
        list.setAdapter(adapter);
        list.setDividerHeight(0);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Tema de la terminal")
            .setView(list)
            .setNegativeButton("Cancelar", null)
            .create();

        list.setOnItemClickListener((parent, view, position, id) -> {
            TermuxBuiltinTheme theme = BUILTIN_THEMES[position];
            applyBuiltinTheme(theme);
            getSharedPreferences("termux_ui", MODE_PRIVATE).edit()
                .putString(PREF_SELECTED_THEME, theme.name).apply();
            dialog.dismiss();
            getDrawer().closeDrawers();
        });

        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(android.graphics.Color.WHITE);
    }

    private void applyBuiltinTheme(TermuxBuiltinTheme theme) {
        try {
            com.termux.shared.termux.TermuxConstants.TERMUX_COLOR_PROPERTIES_FILE
                .getParentFile().mkdirs();
            StringBuilder sb = new StringBuilder();
            sb.append("background=").append(theme.background).append('\n');
            sb.append("foreground=").append(theme.foreground).append('\n');
            sb.append("cursor=").append(theme.cursor).append('\n');
            for (int i = 0; i < theme.palette.length; i++)
                sb.append("color").append(i).append('=').append(theme.palette[i]).append('\n');
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(
                    com.termux.shared.termux.TermuxConstants.TERMUX_COLOR_PROPERTIES_FILE)) {
                fos.write(sb.toString().getBytes("UTF-8"));
            }
            reloadActivityStyling(false);
        } catch (Exception e) {
            showToast("Error aplicando tema: " + e.getMessage(), true);
        }
    }

    // -----------------------------------------------------------------------
    // Terminal fonts
    // -----------------------------------------------------------------------

    private static final String PREF_SELECTED_FONT = "selected_terminal_font";

    private static final class TermuxBuiltinFont {
        final String name;       // Display name
        final String assetPath;  // Path inside assets/
        TermuxBuiltinFont(String name, String assetPath) {
            this.name = name; this.assetPath = assetPath;
        }
    }

    private static final TermuxBuiltinFont[] BUILTIN_FONTS = {
        new TermuxBuiltinFont("Default (Monospace)",   null),
        new TermuxBuiltinFont("JetBrains Mono",        "fonts/JetBrainsMono.ttf"),
        new TermuxBuiltinFont("Fira Code",             "fonts/FiraCode.ttf"),
        new TermuxBuiltinFont("Hack",                  "fonts/Hack.ttf"),
        new TermuxBuiltinFont("Source Code Pro",       "fonts/SourceCodePro.ttf"),
        new TermuxBuiltinFont("Ubuntu Mono",           "fonts/UbuntuMono.ttf"),
    };

    private void setFontPickerButton() {
        ImageButton btn = findViewById(R.id.font_picker_button);
        if (btn != null) btn.setOnClickListener(v -> showFontPickerDialog());
    }

    private void showFontPickerDialog() {
        String currentFont = getSharedPreferences("termux_ui", MODE_PRIVATE)
            .getString(PREF_SELECTED_FONT, "Default (Monospace)");

        android.view.LayoutInflater inflater = android.view.LayoutInflater.from(this);

        // Pre-load all typefaces so the list renders instantly
        final android.graphics.Typeface[] typefaces = new android.graphics.Typeface[BUILTIN_FONTS.length];
        for (int i = 0; i < BUILTIN_FONTS.length; i++) {
            TermuxBuiltinFont f = BUILTIN_FONTS[i];
            if (f.assetPath == null) {
                typefaces[i] = android.graphics.Typeface.MONOSPACE;
            } else {
                try {
                    typefaces[i] = android.graphics.Typeface.createFromAsset(getAssets(), f.assetPath);
                } catch (Exception e) {
                    typefaces[i] = android.graphics.Typeface.MONOSPACE;
                }
            }
        }

        android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() { return BUILTIN_FONTS.length; }
            @Override public Object getItem(int p) { return BUILTIN_FONTS[p]; }
            @Override public long getItemId(int p) { return p; }

            @Override
            public View getView(int position, View convert, ViewGroup parent) {
                if (convert == null)
                    convert = inflater.inflate(R.layout.item_font_picker, parent, false);

                TermuxBuiltinFont f = BUILTIN_FONTS[position];
                boolean selected = f.name.equals(currentFont);

                android.widget.TextView name = convert.findViewById(R.id.font_name);
                android.widget.TextView preview = convert.findViewById(R.id.font_preview);
                android.widget.TextView check = convert.findViewById(R.id.font_check);

                name.setText(f.name);
                name.setTextColor(selected
                    ? android.graphics.Color.parseColor("#4CAF50")
                    : 0xFFCCCCCC);

                // Render the preview in the actual font
                preview.setTypeface(typefaces[position]);

                check.setVisibility(selected ? View.VISIBLE : View.GONE);

                return convert;
            }
        };

        android.widget.ListView list = new android.widget.ListView(this);
        list.setAdapter(adapter);
        list.setDividerHeight(0);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Fuente de la terminal")
            .setView(list)
            .setNegativeButton("Cancelar", null)
            .create();

        list.setOnItemClickListener((parent, view, position, id) -> {
            TermuxBuiltinFont font = BUILTIN_FONTS[position];
            applyBuiltinFont(font);
            getSharedPreferences("termux_ui", MODE_PRIVATE).edit()
                .putString(PREF_SELECTED_FONT, font.name).apply();
            dialog.dismiss();
            getDrawer().closeDrawers();
        });

        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(android.graphics.Color.WHITE);
    }

    private void applyBuiltinFont(TermuxBuiltinFont font) {
        try {
            java.io.File fontFile = com.termux.shared.termux.TermuxConstants.TERMUX_FONT_FILE;
            fontFile.getParentFile().mkdirs();

            if (font.assetPath == null) {
                // "Default" — delete custom font so Termux falls back to MONOSPACE
                fontFile.delete();
            } else {
                // Copy asset to ~/.termux/font.ttf
                try (java.io.InputStream in = getAssets().open(font.assetPath);
                     java.io.FileOutputStream out = new java.io.FileOutputStream(fontFile)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                }
            }
            // Reload font (and colors) without recreating the activity
            if (mTermuxTerminalSessionActivityClient != null)
                mTermuxTerminalSessionActivityClient.checkForFontAndColors();

        } catch (Exception e) {
            showToast("Error aplicando fuente: " + e.getMessage(), true);
        }
    }

    private void setSshAddButton() {
        ImageButton addBtn = findViewById(R.id.ssh_add_button);
        if (addBtn != null) {
            addBtn.setOnClickListener(v -> showSshBookmarkDialog(null));
        }
    }

    private void setSshBookmarksListView() {
        ListView listView = findViewById(R.id.ssh_bookmarks_list);
        if (listView == null) return;
        refreshSshBookmarksList(listView);
    }

    @SuppressLint("SetTextI18n")
    private void refreshSshBookmarksList(ListView listView) {
        java.util.List<SshBookmark> bookmarks = mSshBookmarkManager.getAll();

        ArrayAdapter<SshBookmark> adapter = new ArrayAdapter<SshBookmark>(
                this, R.layout.item_ssh_bookmark, R.id.ssh_bookmark_name, bookmarks) {
            @androidx.annotation.NonNull
            @Override
            public View getView(int position, @androidx.annotation.Nullable View convertView,
                                @androidx.annotation.NonNull android.view.ViewGroup parent) {
                if (convertView == null) {
                    convertView = getLayoutInflater().inflate(R.layout.item_ssh_bookmark, parent, false);
                }
                SshBookmark bm = getItem(position);
                if (bm != null) {
                    ((TextView) convertView.findViewById(R.id.ssh_bookmark_name)).setText(bm.getDisplayName());
                    String detail = (bm.user != null && !bm.user.isEmpty())
                            ? bm.user + "@" + bm.host : bm.host;
                    if (bm.port != 22) detail += ":" + bm.port;
                    ((TextView) convertView.findViewById(R.id.ssh_bookmark_host)).setText(detail);

                    android.widget.ImageButton deleteBtn =
                        convertView.findViewById(R.id.ssh_bookmark_delete);
                    deleteBtn.setVisibility(View.VISIBLE);
                    deleteBtn.setOnClickListener(v -> {
                        if (mSshBookmarkManager.getAll().size() <= 1) {
                            Toast.makeText(TermuxActivity.this,
                                "No puedes eliminar la única conexión",
                                Toast.LENGTH_SHORT).show();
                            return;
                        }
                        confirmDeleteSshBookmark(bm, listView);
                    });
                }
                return convertView;
            }
        };

        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (mTermuxTerminalSessionActivityClient != null) {
                mTermuxTerminalSessionActivityClient.addSshSession(bookmarks.get(position));
            }
        });
        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            showSshBookmarkDialog(bookmarks.get(position));
            return true;
        });
    }

    /** Ask the user before deleting an SSH bookmark, then refresh the drawer list. */
    private void confirmDeleteSshBookmark(SshBookmark bm, ListView listView) {
        new android.app.AlertDialog.Builder(this)
            .setTitle("Eliminar conexión")
            .setMessage("¿Eliminar \"" + bm.getDisplayName() + "\"?")
            .setPositiveButton("Eliminar", (d, w) -> {
                mSshBookmarkManager.delete(bm.id);
                refreshSshBookmarksList(listView);
                updateSshManagerButton();
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void showSshBookmarkDialog(@androidx.annotation.Nullable SshBookmark existing) {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_ssh_bookmark, null);
        EditText nameField    = dialogView.findViewById(R.id.ssh_field_name);
        EditText hostField    = dialogView.findViewById(R.id.ssh_field_host);
        EditText userField    = dialogView.findViewById(R.id.ssh_field_user);
        EditText portField    = dialogView.findViewById(R.id.ssh_field_port);
        EditText identField   = dialogView.findViewById(R.id.ssh_field_identity);

        if (existing != null) {
            nameField.setText(existing.name);
            hostField.setText(existing.host);
            userField.setText(existing.user);
            portField.setText(existing.port != 22 ? String.valueOf(existing.port) : "");
            identField.setText(existing.identityFile);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(existing == null ? "Nueva conexión SSH" : "Editar conexión SSH")
                .setView(dialogView)
                .setPositiveButton("Guardar", (d, w) -> {
                    String host = hostField.getText().toString().trim();
                    if (host.isEmpty()) return;
                    SshBookmark bm = (existing != null) ? existing : new SshBookmark();
                    bm.name = nameField.getText().toString().trim();
                    bm.host = host;
                    bm.user = userField.getText().toString().trim();
                    String portStr = portField.getText().toString().trim();
                    try {
                        bm.port = portStr.isEmpty() ? 22 : Integer.parseInt(portStr);
                    } catch (NumberFormatException e) {
                        bm.port = 22;
                    }
                    bm.identityFile = identField.getText().toString().trim();
                    mSshBookmarkManager.save(bm);
                    setSshBookmarksListView();
                })
                .setNegativeButton("Cancelar", null);

        if (existing != null) {
            builder.setNeutralButton("Eliminar", (d, w) -> {
                mSshBookmarkManager.delete(existing.id);
                setSshBookmarksListView();
            });
        }

        builder.show();
    }

    // -----------------------------------------------------------------------
    // Getters for SSH and macro managers
    // -----------------------------------------------------------------------

    public SshBookmarkManager getSshBookmarkManager() {
        return mSshBookmarkManager;
    }

    public TextMacroManager getTextMacroManager() {
        return mTextMacroManager;
    }

    public static void updateTermuxActivityStyling(Context context, boolean recreateActivity) {
        // Make sure that terminal styling is always applied.
        Intent stylingIntent = new Intent(TERMUX_ACTIVITY.ACTION_RELOAD_STYLE);
        stylingIntent.putExtra(TERMUX_ACTIVITY.EXTRA_RECREATE_ACTIVITY, recreateActivity);
        context.sendBroadcast(stylingIntent);
    }

    private void registerTermuxActivityBroadcastReceiver() {
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_NOTIFY_APP_CRASH);
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_RELOAD_STYLE);
        intentFilter.addAction(TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS);

        registerReceiver(mTermuxActivityBroadcastReceiver, intentFilter);
    }

    private void unregisterTermuxActivityBroadcastReceiver() {
        unregisterReceiver(mTermuxActivityBroadcastReceiver);
    }

    private void fixTermuxActivityBroadcastReceiverIntent(Intent intent) {
        if (intent == null) return;

        String extraReloadStyle = intent.getStringExtra(TERMUX_ACTIVITY.EXTRA_RELOAD_STYLE);
        if ("storage".equals(extraReloadStyle)) {
            intent.removeExtra(TERMUX_ACTIVITY.EXTRA_RELOAD_STYLE);
            intent.setAction(TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS);
        }
    }

    class TermuxActivityBroadcastReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;

            if (mIsVisible) {
                fixTermuxActivityBroadcastReceiverIntent(intent);

                switch (intent.getAction()) {
                    case TERMUX_ACTIVITY.ACTION_NOTIFY_APP_CRASH:
                        Logger.logDebug(LOG_TAG, "Received intent to notify app crash");
                        TermuxCrashUtils.notifyAppCrashFromCrashLogFile(context, LOG_TAG);
                        return;
                    case TERMUX_ACTIVITY.ACTION_RELOAD_STYLE:
                        Logger.logDebug(LOG_TAG, "Received intent to reload styling");
                        reloadActivityStyling(intent.getBooleanExtra(TERMUX_ACTIVITY.EXTRA_RECREATE_ACTIVITY, true));
                        return;
                    case TERMUX_ACTIVITY.ACTION_REQUEST_PERMISSIONS:
                        Logger.logDebug(LOG_TAG, "Received intent to request storage permissions");
                        requestStoragePermission(false);
                        return;
                    default:
                }
            }
        }
    }

    private void reloadActivityStyling(boolean recreateActivity) {
        if (mProperties != null) {
            reloadProperties();

            if (mExtraKeysView != null) {
                mExtraKeysView.setButtonTextAllCaps(mProperties.shouldExtraKeysTextBeAllCaps());
                mExtraKeysView.reload(mTermuxTerminalExtraKeys.getExtraKeysInfo(), mTerminalToolbarDefaultHeight);
            }

            // Update NightMode.APP_NIGHT_MODE
            TermuxThemeUtils.setAppNightMode(mProperties.getNightMode());
        }

        setMargins();
        setTerminalToolbarHeight();

        FileReceiverActivity.updateFileReceiverActivityComponentsState(this);

        if (mTermuxTerminalSessionActivityClient != null)
            mTermuxTerminalSessionActivityClient.onReloadActivityStyling();

        if (mTermuxTerminalViewClient != null)
            mTermuxTerminalViewClient.onReloadActivityStyling();

        // To change the activity and drawer theme, activity needs to be recreated.
        // It will destroy the activity, including all stored variables and views, and onCreate()
        // will be called again. Extra keys input text, terminal sessions and transcripts will be preserved.
        if (recreateActivity) {
            Logger.logDebug(LOG_TAG, "Recreating activity");
            TermuxActivity.this.recreate();
        }
    }



    public static void startTermuxActivity(@NonNull final Context context) {
        ActivityUtils.startActivity(context, newInstance(context));
    }

    public static Intent newInstance(@NonNull final Context context) {
        Intent intent = new Intent(context, TermuxActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

}
