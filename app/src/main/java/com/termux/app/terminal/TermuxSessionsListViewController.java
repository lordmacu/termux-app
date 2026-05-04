package com.termux.app.terminal;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.termux.shell.command.runner.terminal.TermuxSession;
import com.termux.shared.theme.NightMode;
import com.termux.shared.theme.ThemeUtils;
import com.termux.terminal.TerminalSession;

import java.util.List;

public class TermuxSessionsListViewController extends ArrayAdapter<TermuxSession> implements AdapterView.OnItemClickListener, AdapterView.OnItemLongClickListener {

    final TermuxActivity mActivity;

    final StyleSpan boldSpan = new StyleSpan(Typeface.BOLD);
    final StyleSpan italicSpan = new StyleSpan(Typeface.ITALIC);

    public TermuxSessionsListViewController(TermuxActivity activity, List<TermuxSession> sessionList) {
        super(activity.getApplicationContext(), R.layout.item_terminal_sessions_list, sessionList);
        this.mActivity = activity;
    }

    @SuppressLint("SetTextI18n")
    @NonNull
    @Override
    public View getView(int position, View convertView, @NonNull ViewGroup parent) {
        View sessionRowView = convertView;
        if (sessionRowView == null) {
            LayoutInflater inflater = mActivity.getLayoutInflater();
            sessionRowView = inflater.inflate(R.layout.item_terminal_sessions_list, parent, false);
        }

        TextView sessionTitleView = sessionRowView.findViewById(R.id.session_title);

        TerminalSession sessionAtRow = getItem(position).getTerminalSession();
        if (sessionAtRow == null) {
            sessionTitleView.setText("null session");
            return sessionRowView;
        }

        boolean shouldEnableDarkTheme = ThemeUtils.shouldEnableDarkTheme(mActivity, NightMode.getAppNightMode().getName());

        if (shouldEnableDarkTheme) {
            sessionTitleView.setBackground(
                ContextCompat.getDrawable(mActivity, R.drawable.session_background_black_selected)
            );
        }

        String name = sessionAtRow.mSessionName;
        String sessionTitle = sessionAtRow.getTitle();

        String numberPart = "[" + (position + 1) + "] ";
        String sessionNamePart = (TextUtils.isEmpty(name) ? "" : name);
        String sessionTitlePart = (TextUtils.isEmpty(sessionTitle) ? "" : ((sessionNamePart.isEmpty() ? "" : "\n") + sessionTitle));

        String fullSessionTitle = numberPart + sessionNamePart + sessionTitlePart;
        SpannableString fullSessionTitleStyled = new SpannableString(fullSessionTitle);
        fullSessionTitleStyled.setSpan(boldSpan, 0, numberPart.length() + sessionNamePart.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        fullSessionTitleStyled.setSpan(italicSpan, numberPart.length() + sessionNamePart.length(), fullSessionTitle.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        sessionTitleView.setText(fullSessionTitleStyled);

        boolean sessionRunning = sessionAtRow.isRunning();

        if (sessionRunning) {
            sessionTitleView.setPaintFlags(sessionTitleView.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        } else {
            sessionTitleView.setPaintFlags(sessionTitleView.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        }
        int defaultColor = shouldEnableDarkTheme ? Color.WHITE : Color.BLACK;
        int color = sessionRunning || sessionAtRow.getExitStatus() == 0 ? defaultColor : Color.RED;
        sessionTitleView.setTextColor(color);

        ImageButton deleteBtn = sessionRowView.findViewById(R.id.session_delete);
        if (deleteBtn != null) {
            deleteBtn.setOnClickListener(v -> {
                if (getCount() <= 1) {
                    Toast.makeText(mActivity,
                        "No puedes cerrar la única sesión",
                        Toast.LENGTH_SHORT).show();
                    return;
                }
                final TermuxSession toRemove = getItem(position);
                if (toRemove == null) return;
                final String label = TextUtils.isEmpty(sessionAtRow.mSessionName)
                    ? "[" + (position + 1) + "]"
                    : sessionAtRow.mSessionName;
                final TerminalSession ts = toRemove.getTerminalSession();
                new android.app.AlertDialog.Builder(mActivity)
                    .setTitle("Cerrar sesión")
                    .setMessage("¿Cerrar la sesión " + label + "?")
                    .setPositiveButton("Cerrar", (d, w) -> {
                        android.util.Log.i("SessionDelete", "User confirmed delete for " + label);
                        android.util.Log.i("SessionDelete",
                            "TerminalSession=" + ts + ", isRunning=" + (ts != null && ts.isRunning()));
                        if (ts != null) {
                            ts.finishIfRunning();
                            android.util.Log.i("SessionDelete", "finishIfRunning() called");
                        }
                        // Force-remove from service list in case the exit callback is delayed.
                        mActivity.getTerminalView().postDelayed(() -> {
                            try {
                                com.termux.app.TermuxService svc = mActivity.getTermuxService();
                                if (svc == null) {
                                    android.util.Log.w("SessionDelete", "svc is null!");
                                    return;
                                }
                                int idx = svc.getIndexOfSession(ts);
                                int sizeBefore = svc.getTermuxSessionsSize();
                                android.util.Log.i("SessionDelete",
                                    "Post-kill check: index=" + idx + ", size=" + sizeBefore);
                                if (idx >= 0) {
                                    android.util.Log.w("SessionDelete",
                                        "Session still present after SIGKILL, forcing removal");
                                    boolean removed = svc.getTermuxSessions().remove(toRemove);
                                    int sizeAfter = svc.getTermuxSessionsSize();
                                    android.util.Log.i("SessionDelete",
                                        "Direct list.remove() returned=" + removed
                                        + ", sizeAfter=" + sizeAfter);
                                    notifyDataSetChanged();
                                    android.util.Log.i("SessionDelete",
                                        "notifyDataSetChanged() called; adapter count=" + getCount());
                                }
                            } catch (Throwable t) {
                                android.util.Log.e("SessionDelete", "Force-remove failed", t);
                            }
                        }, 500);
                    })
                    .setNegativeButton("Cancelar", null)
                    .show();
            });
        }
        return sessionRowView;
    }

    @Override
    public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
        TermuxSession clickedSession = getItem(position);
        mActivity.getTermuxTerminalSessionClient().setCurrentSession(clickedSession.getTerminalSession());
        mActivity.getDrawer().closeDrawers();
    }

    @Override
    public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
        final TermuxSession selectedSession = getItem(position);
        mActivity.getTermuxTerminalSessionClient().renameSession(selectedSession.getTerminalSession());
        return true;
    }

}
