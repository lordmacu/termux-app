package com.termux.app.terminal.io;

import android.annotation.SuppressLint;
import android.view.Gravity;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.drawerlayout.widget.DrawerLayout;

import com.termux.app.TermuxActivity;
import com.termux.app.terminal.TermuxTerminalSessionActivityClient;
import com.termux.app.terminal.TermuxTerminalViewClient;
import com.termux.shared.logger.Logger;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.extrakeys.ExtraKeysConstants;
import com.termux.shared.termux.extrakeys.ExtraKeysInfo;
import com.termux.shared.termux.settings.properties.TermuxPropertyConstants;
import com.termux.shared.termux.settings.properties.TermuxSharedProperties;
import com.termux.shared.termux.terminal.io.TerminalExtraKeys;
import com.termux.terminal.TerminalSession;
import com.termux.view.TerminalView;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;

public class TermuxTerminalExtraKeys extends TerminalExtraKeys {

    private ExtraKeysInfo mExtraKeysInfo;

    final TermuxActivity mActivity;
    final TermuxTerminalViewClient mTermuxTerminalViewClient;
    final TermuxTerminalSessionActivityClient mTermuxTerminalSessionActivityClient;

    private static final String LOG_TAG = "TermuxTerminalExtraKeys";

    /** AI tools we detect and show as extra key buttons. */
    private static final String[][] AI_TOOLS = {
        { "claude",   "CLAUDE"   },
        { "codex",    "CODEX"    },
        { "opencode", "OPENCODE" },
    };

    public TermuxTerminalExtraKeys(TermuxActivity activity, @NonNull TerminalView terminalView,
                                   TermuxTerminalViewClient termuxTerminalViewClient,
                                   TermuxTerminalSessionActivityClient termuxTerminalSessionActivityClient) {
        super(terminalView);

        mActivity = activity;
        mTermuxTerminalViewClient = termuxTerminalViewClient;
        mTermuxTerminalSessionActivityClient = termuxTerminalSessionActivityClient;

        setExtraKeys();
    }

    /** Returns true if the command binary is found in any of Termux's known bin locations. */
    private boolean isAiToolInstalled(String command) {
        String[] paths = {
            TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/" + command,
            TermuxConstants.TERMUX_HOME_DIR_PATH + "/bin/" + command,
            TermuxConstants.TERMUX_HOME_DIR_PATH + "/.local/bin/" + command,
            TermuxConstants.TERMUX_HOME_DIR_PATH + "/.npm-global/bin/" + command,
            TermuxConstants.TERMUX_HOME_DIR_PATH + "/.opencode/bin/" + command,
            TermuxConstants.TERMUX_HOME_DIR_PATH + "/.bun/bin/" + command,
            TermuxConstants.TERMUX_HOME_DIR_PATH + "/.cargo/bin/" + command,
        };
        for (String path : paths) {
            boolean exists = new File(path).exists();
            android.util.Log.i("AiToolDetect", command + " @ " + path + " → " + exists);
            if (exists) return true;
        }
        android.util.Log.w("AiToolDetect", command + " NOT FOUND in any known path");
        return false;
    }

    /**
     * Appends a row of installed AI tool keys to the extra keys JSON matrix.
     * Returns the original string unchanged if nothing is installed or parsing fails.
     */
    private String injectAiToolsRow(String extrakeys) {
        try {
            JSONArray aiRow = new JSONArray();
            for (String[] tool : AI_TOOLS) {
                if (isAiToolInstalled(tool[0])) aiRow.put(tool[1]);
            }
            if (aiRow.length() == 0) return extrakeys;

            JSONArray matrix = new JSONArray(extrakeys);
            matrix.put(aiRow);
            return matrix.toString();
        } catch (JSONException e) {
            return extrakeys;
        }
    }

    /** Set the terminal extra keys and style. */
    private void setExtraKeys() {
        mExtraKeysInfo = null;

        try {
            String extrakeys = (String) mActivity.getProperties().getInternalPropertyValue(TermuxPropertyConstants.KEY_EXTRA_KEYS, true);
            String extraKeysStyle = (String) mActivity.getProperties().getInternalPropertyValue(TermuxPropertyConstants.KEY_EXTRA_KEYS_STYLE, true);

            ExtraKeysConstants.ExtraKeyDisplayMap extraKeyDisplayMap = ExtraKeysInfo.getCharDisplayMapForStyle(extraKeysStyle);
            if (ExtraKeysConstants.EXTRA_KEY_DISPLAY_MAPS.DEFAULT_CHAR_DISPLAY.equals(extraKeyDisplayMap) && !TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE.equals(extraKeysStyle)) {
                Logger.logError(TermuxSharedProperties.LOG_TAG, "The style \"" + extraKeysStyle + "\" for the key \"" + TermuxPropertyConstants.KEY_EXTRA_KEYS_STYLE + "\" is invalid. Using default style instead.");
                extraKeysStyle = TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE;
            }

            // Inject AI tools as a 3rd row if any are installed
            extrakeys = injectAiToolsRow(extrakeys);

            mExtraKeysInfo = new ExtraKeysInfo(extrakeys, extraKeysStyle, ExtraKeysConstants.CONTROL_CHARS_ALIASES);
        } catch (JSONException e) {
            Logger.showToast(mActivity, "Could not load and set the \"" + TermuxPropertyConstants.KEY_EXTRA_KEYS + "\" property from the properties file: " + e.toString(), true);
            Logger.logStackTraceWithMessage(LOG_TAG, "Could not load and set the \"" + TermuxPropertyConstants.KEY_EXTRA_KEYS + "\" property from the properties file: ", e);

            try {
                mExtraKeysInfo = new ExtraKeysInfo(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS, TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE, ExtraKeysConstants.CONTROL_CHARS_ALIASES);
            } catch (JSONException e2) {
                Logger.showToast(mActivity, "Can't create default extra keys", true);
                Logger.logStackTraceWithMessage(LOG_TAG, "Could create default extra keys: ", e);
                mExtraKeysInfo = null;
            }
        }
    }

    public ExtraKeysInfo getExtraKeysInfo() {
        return mExtraKeysInfo;
    }

    /**
     * Switch between the normal extra keys layout and a reduced AI-mode layout.
     * AI mode hides ESC, CLEAR, CTRL, ALT — keeps TAB, -, UP, /, CC, LEFT, DOWN, RIGHT.
     */
    public void setExtraKeysForAiMode(boolean aiMode) {
        try {
            String json = aiMode
                ? "[['TAB','PHRASES','UP',{key: '-', popup: '|'},'/'],['CC','AIOPT','VOICE','LEFT','DOWN','RIGHT','KEYBOARD']]"
                : injectAiToolsRow((String) mActivity.getProperties()
                    .getInternalPropertyValue(TermuxPropertyConstants.KEY_EXTRA_KEYS, true));
            String style = (String) mActivity.getProperties()
                .getInternalPropertyValue(TermuxPropertyConstants.KEY_EXTRA_KEYS_STYLE, true);
            mExtraKeysInfo = new ExtraKeysInfo(json, style, ExtraKeysConstants.CONTROL_CHARS_ALIASES);
        } catch (JSONException e) {
            // keep current layout unchanged if parsing fails
        }
    }

    @SuppressLint("RtlHardcoded")
    @Override
    public void onTerminalExtraKeyButtonClick(View view, String key, boolean ctrlDown, boolean altDown, boolean shiftDown, boolean fnDown) {
        if ("KEYBOARD".equals(key)) {
            if (mTermuxTerminalViewClient != null)
                mTermuxTerminalViewClient.onToggleSoftKeyboardRequest();
        } else if ("DRAWER".equals(key)) {
            DrawerLayout drawerLayout = mTermuxTerminalViewClient.getActivity().getDrawer();
            if (drawerLayout.isDrawerOpen(Gravity.LEFT))
                drawerLayout.closeDrawer(Gravity.LEFT);
            else
                drawerLayout.openDrawer(Gravity.LEFT);
        } else if ("CC".equals(key)) {
            // Double Ctrl+C — exits Claude/Codex, then clears screen
            TerminalSession session = mActivity.getCurrentSession();
            if (session != null && session.isRunning()) {
                session.write("\u0003\u0003");
                mActivity.getTerminalView().postDelayed(() -> {
                    if (session.isRunning()) session.write("clear\r");
                }, 400);
            }
            mActivity.markExitingAiTool(session);
        } else if ("CLEAR".equals(key)) {
            TerminalSession session = mActivity.getCurrentSession();
            if (session != null && session.isRunning()) session.write("clear\r");
        } else if ("PHRASES".equals(key)) {
            mActivity.togglePhraseBar();
        } else if ("AIOPT".equals(key)) {
            mActivity.showAiOptimizeDialog();
        } else if ("VOICE".equals(key)) {
            TerminalView terminalView = mTermuxTerminalViewClient.getActivity().getTerminalView();
            android.util.Log.d("VoiceDebug", "VOICE pressed, terminalView=" + terminalView + " hashCode=" + terminalView.hashCode());
            if (terminalView != null) {
                boolean currentlyEnabled = terminalView.isVoiceOptimizeEnabled();
                android.util.Log.d("VoiceDebug", "VOICE: currentlyEnabled=" + currentlyEnabled);
                terminalView.setVoiceOptimizeEnabled(!currentlyEnabled);
                android.util.Log.d("VoiceDebug", "VOICE: new value=" + terminalView.isVoiceOptimizeEnabled());
                android.widget.Toast.makeText(mActivity,
                    !currentlyEnabled ? "Voice optimize ON" : "Voice optimize OFF",
                    android.widget.Toast.LENGTH_SHORT).show();
            } else {
                android.util.Log.d("VoiceDebug", "VOICE: terminalView is NULL!");
            }
        } else if ("KEYBOARD".equals(key)) {
            if (mTermuxTerminalViewClient != null)
                mTermuxTerminalViewClient.onToggleSoftKeyboardRequest();
        } else if ("CLAUDE".equals(key)) {
            TerminalSession session = mActivity.getCurrentSession();
            if (session != null && session.isRunning()) session.write("claude\r");
        } else if ("CODEX".equals(key)) {
            TerminalSession session = mActivity.getCurrentSession();
            if (session != null && session.isRunning()) session.write("codex\r");
        } else if ("OPENCODE".equals(key)) {
            TerminalSession session = mActivity.getCurrentSession();
            if (session != null && session.isRunning()) session.write("opencode\r");
        } else if ("PASTE".equals(key)) {
            if (mTermuxTerminalSessionActivityClient != null)
                mTermuxTerminalSessionActivityClient.onPasteTextFromClipboard(null);
        } else if ("SCROLL".equals(key)) {
            TerminalView terminalView = mTermuxTerminalViewClient.getActivity().getTerminalView();
            if (terminalView != null && terminalView.mEmulator != null)
                terminalView.mEmulator.toggleAutoScrollDisabled();
        } else {
            super.onTerminalExtraKeyButtonClick(view, key, ctrlDown, altDown, shiftDown, fnDown);
        }
    }

}
