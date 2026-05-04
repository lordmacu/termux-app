package com.termux.app.terminal.io;

import android.app.AlertDialog;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import com.google.android.material.button.MaterialButton;
import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.terminal.TerminalSession;

import java.io.File;
import java.util.List;

public class TerminalToolbarViewPager {

    public static class PageAdapter extends PagerAdapter {

        final TermuxActivity mActivity;
        String mSavedTextInput;
        private View mMacrosRoot;

        public PageAdapter(TermuxActivity activity, String savedTextInput) {
            this.mActivity = activity;
            this.mSavedTextInput = savedTextInput;
        }

        @Override
        public int getCount() {
            return 3;
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
            return view == object;
        }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup collection, int position) {
            LayoutInflater inflater = LayoutInflater.from(mActivity);
            View layout;
            if (position == 0) {
                layout = inflater.inflate(R.layout.view_terminal_toolbar_extra_keys, collection, false);
                ExtraKeysView extraKeysView = (ExtraKeysView) layout;
                extraKeysView.setExtraKeysViewClient(mActivity.getTermuxTerminalExtraKeys());
                extraKeysView.setButtonTextAllCaps(mActivity.getProperties().shouldExtraKeysTextBeAllCaps());
                mActivity.setExtraKeysView(extraKeysView);
                extraKeysView.reload(mActivity.getTermuxTerminalExtraKeys().getExtraKeysInfo(),
                    mActivity.getTerminalToolbarDefaultHeight());

                // apply extra keys fix if enabled in prefs
                if (mActivity.getProperties().isUsingFullScreen() && mActivity.getProperties().isUsingFullScreenWorkAround()) {
                    FullScreenWorkAround.apply(mActivity);
                }

            } else if (position == 1) {
                layout = inflater.inflate(R.layout.view_terminal_toolbar_text_input, collection, false);
                final EditText editText = layout.findViewById(R.id.terminal_toolbar_text_input);

                if (mSavedTextInput != null) {
                    editText.setText(mSavedTextInput);
                    mSavedTextInput = null;
                }

                editText.setOnEditorActionListener((v, actionId, event) -> {
                    TerminalSession session = mActivity.getCurrentSession();
                    if (session != null) {
                        if (session.isRunning()) {
                            String textToSend = editText.getText().toString();
                            if (textToSend.length() == 0) textToSend = "\r";
                            session.write(textToSend);
                        } else {
                            mActivity.getTermuxTerminalSessionClient().removeFinishedSession(session);
                        }
                        editText.setText("");
                    }
                    return true;
                });
            } else {
                // Page 2: Text macros / shortcuts
                layout = inflater.inflate(R.layout.view_terminal_toolbar_macros, collection, false);
                mMacrosRoot = layout;
                populateMacros(layout);
            }
            collection.addView(layout);
            return layout;
        }

        /** Refreshes the macros page (AI buttons + user macros). Safe to call at any time. */
        public void refreshMacros() {
            if (mMacrosRoot != null) populateMacros(mMacrosRoot);
        }

        /** Returns true if a command binary exists anywhere in Termux's known bin paths. */
        private boolean isCommandAvailable(String command) {
            String[] paths = {
                TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/" + command,
                TermuxConstants.TERMUX_HOME_DIR_PATH + "/bin/" + command,
                TermuxConstants.TERMUX_HOME_DIR_PATH + "/.local/bin/" + command,
                TermuxConstants.TERMUX_HOME_DIR_PATH + "/.npm-global/bin/" + command,
                TermuxConstants.TERMUX_HOME_DIR_PATH + "/node_modules/.bin/" + command,
            };
            for (String path : paths) {
                if (new File(path).exists()) return true;
            }
            // Fallback: ask `which` (runs fast, synchronous is fine here)
            try {
                Process p = Runtime.getRuntime().exec(new String[]{
                    TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/which", command
                });
                return p.waitFor() == 0;
            } catch (Exception ignored) {}
            return false;
        }

        /** Adds a filled button for an AI tool if it's installed. */
        private void addAiToolButton(LinearLayout container, String command, String label) {
            if (!isCommandAvailable(command)) return;

            MaterialButton btn = new MaterialButton(mActivity, null,
                com.google.android.material.R.attr.materialButtonStyle);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
            lp.setMargins(3, 3, 3, 3);
            btn.setLayoutParams(lp);
            btn.setText(label);
            btn.setTextSize(12f);
            btn.setPaddingRelative(18, 0, 18, 0);
            btn.setMinWidth(0);
            btn.setMinimumWidth(0);
            btn.setOnClickListener(v -> {
                TerminalSession session = mActivity.getCurrentSession();
                if (session != null && session.isRunning()) {
                    session.write(command + "\r");
                }
            });
            container.addView(btn);
        }

        /** Build macro buttons dynamically from stored macros. */
        private void populateMacros(View root) {
            LinearLayout container = root.findViewById(R.id.macros_container);
            container.removeAllViews();

            // AI tool buttons — only shown if the binary is installed
            addAiToolButton(container, "claude", "Claude");
            addAiToolButton(container, "codex", "Codex");

            TextMacroManager manager = mActivity.getTextMacroManager();
            List<TextMacro> macros = manager.getAll();

            for (TextMacro macro : macros) {
                MaterialButton btn = makeMacroButton(macro.label);
                btn.setOnClickListener(v -> {
                    TerminalSession session = mActivity.getCurrentSession();
                    if (session != null && session.isRunning()) {
                        String text = macro.text != null ? macro.text : "";
                        if (macro.sendEnter) text += "\r";
                        session.write(text);
                    }
                });
                btn.setOnLongClickListener(v -> {
                    showEditMacroDialog(macro, root);
                    return true;
                });
                container.addView(btn);
            }

            // "+" button to add new macro
            MaterialButton addBtn = makeMacroButton("+");
            addBtn.setOnClickListener(v -> showAddMacroDialog(root));
            container.addView(addBtn);
        }

        private MaterialButton makeMacroButton(String label) {
            MaterialButton btn = new MaterialButton(mActivity, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
            lp.setMargins(3, 3, 3, 3);
            btn.setLayoutParams(lp);
            btn.setText(label);
            btn.setTextSize(12f);
            btn.setTextColor(Color.WHITE);
            btn.setPaddingRelative(16, 0, 16, 0);
            btn.setMinWidth(0);
            btn.setMinimumWidth(0);
            return btn;
        }

        private void showAddMacroDialog(View root) {
            View dialogView = buildMacroDialogView(null);
            new AlertDialog.Builder(mActivity)
                .setTitle("Nuevo acceso rápido")
                .setView(dialogView)
                .setPositiveButton("Guardar", (d, w) -> {
                    TextMacro macro = readMacroFromDialog(dialogView, null);
                    if (macro != null) {
                        mActivity.getTextMacroManager().save(macro);
                        populateMacros(root);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
        }

        private void showEditMacroDialog(TextMacro existing, View root) {
            View dialogView = buildMacroDialogView(existing);
            new AlertDialog.Builder(mActivity)
                .setTitle("Editar acceso rápido")
                .setView(dialogView)
                .setPositiveButton("Guardar", (d, w) -> {
                    TextMacro macro = readMacroFromDialog(dialogView, existing.id);
                    if (macro != null) {
                        mActivity.getTextMacroManager().save(macro);
                        populateMacros(root);
                    }
                })
                .setNeutralButton("Eliminar", (d, w) -> {
                    mActivity.getTextMacroManager().delete(existing.id);
                    populateMacros(root);
                })
                .setNegativeButton("Cancelar", null)
                .show();
        }

        private View buildMacroDialogView(TextMacro existing) {
            LinearLayout layout = new LinearLayout(mActivity);
            layout.setOrientation(LinearLayout.VERTICAL);
            int pad = (int) (16 * mActivity.getResources().getDisplayMetrics().density);
            layout.setPadding(pad, pad, pad, pad);

            EditText labelField = new EditText(mActivity);
            labelField.setHint("Etiqueta del botón (ej: yes)");
            labelField.setTag("label");
            if (existing != null) labelField.setText(existing.label);
            layout.addView(labelField);

            EditText textField = new EditText(mActivity);
            textField.setHint("Texto a enviar (vacío = solo Enter)");
            textField.setTag("text");
            if (existing != null) textField.setText(existing.text);
            layout.addView(textField);

            CheckBox enterBox = new CheckBox(mActivity);
            enterBox.setText("Enviar Enter al final");
            enterBox.setTag("enter");
            enterBox.setChecked(existing == null || existing.sendEnter);
            layout.addView(enterBox);

            return layout;
        }

        private TextMacro readMacroFromDialog(View dialogView, String existingId) {
            EditText labelField = (EditText) ((LinearLayout) dialogView).findViewWithTag("label");
            EditText textField = (EditText) ((LinearLayout) dialogView).findViewWithTag("text");
            CheckBox enterBox = (CheckBox) ((LinearLayout) dialogView).findViewWithTag("enter");

            String label = labelField.getText().toString().trim();
            if (label.isEmpty()) return null;

            TextMacro macro = new TextMacro();
            macro.id = existingId;
            macro.label = label;
            macro.text = textField.getText().toString();
            macro.sendEnter = enterBox.isChecked();
            return macro;
        }

        @Override
        public void destroyItem(@NonNull ViewGroup collection, int position, @NonNull Object view) {
            collection.removeView((View) view);
        }

    }



    public static class OnPageChangeListener extends ViewPager.SimpleOnPageChangeListener {

        final TermuxActivity mActivity;
        final ViewPager mTerminalToolbarViewPager;

        public OnPageChangeListener(TermuxActivity activity, ViewPager viewPager) {
            this.mActivity = activity;
            this.mTerminalToolbarViewPager = viewPager;
        }

        @Override
        public void onPageSelected(int position) {
            if (position == 0) {
                mActivity.getTerminalView().requestFocus();
            } else if (position == 1) {
                final EditText editText = mTerminalToolbarViewPager.findViewById(R.id.terminal_toolbar_text_input);
                if (editText != null) editText.requestFocus();
            } else {
                // Macros page: refresh AI tool buttons on every visit
                mActivity.getTerminalView().requestFocus();
                PageAdapter adapter = (PageAdapter) mTerminalToolbarViewPager.getAdapter();
                if (adapter != null) adapter.refreshMacros();
            }
        }

    }

}
