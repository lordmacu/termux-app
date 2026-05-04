package com.termux.app.ssh;

import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.tabs.TabLayout;
import com.termux.R;
import com.termux.shared.activity.media.AppCompatActivityUtils;
import com.termux.shared.theme.NightMode;

import java.util.List;

/**
 * SSH manager with two tabs:
 *  - Conexiones: saved SSH bookmarks
 *  - Claves SSH: keys found in ~/.ssh/
 */
public class SshManagerActivity extends AppCompatActivity {

    public static final String EXTRA_BOOKMARK_ID = "ssh_bookmark_id";

    // --- Connections tab ---
    private SshBookmarkManager mManager;
    private List<SshBookmark> mBookmarks;
    private ArrayAdapter<SshBookmark> mBookmarkAdapter;
    private ListView mBookmarkList;
    private View mBookmarkEmpty;

    // --- Keys tab ---
    private List<SshKey> mKeys;
    private ArrayAdapter<SshKey> mKeyAdapter;
    private ListView mKeyList;
    private View mKeyEmpty;

    // --- Shared ---
    private View mTabConnections;
    private View mTabKeys;
    private FloatingActionButton mFab;
    private int mCurrentTab = 0;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppCompatActivityUtils.setNightMode(this, NightMode.getAppNightMode().getName(), true);
        setContentView(R.layout.activity_ssh_manager);

        Toolbar toolbar = findViewById(R.id.ssh_manager_toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);

        // Tab containers
        mTabConnections = findViewById(R.id.tab_connections);
        mTabKeys = findViewById(R.id.tab_keys);

        // Connections
        mBookmarkList = findViewById(R.id.ssh_manager_list);
        mBookmarkEmpty = findViewById(R.id.ssh_manager_empty);
        mManager = new SshBookmarkManager(this);

        // Keys
        mKeyList = findViewById(R.id.ssh_keys_list);
        mKeyEmpty = findViewById(R.id.ssh_keys_empty);

        // FAB
        mFab = findViewById(R.id.ssh_manager_fab);
        mFab.setOnClickListener(v -> {
            if (mCurrentTab == 0) showBookmarkDialog(null);
            else showAddKeyDialog();
        });

        // Tabs
        TabLayout tabs = findViewById(R.id.ssh_manager_tabs);
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                mCurrentTab = tab.getPosition();
                mTabConnections.setVisibility(mCurrentTab == 0 ? View.VISIBLE : View.GONE);
                mTabKeys.setVisibility(mCurrentTab == 1 ? View.VISIBLE : View.GONE);
                if (mCurrentTab == 1) refreshKeyList();
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {
                if (tab.getPosition() == 1) refreshKeyList();
            }
        });

        refreshBookmarkList();
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    // =========================================================================
    // CONNECTIONS TAB
    // =========================================================================

    private void refreshBookmarkList() {
        mBookmarks = mManager.getAll();
        mBookmarkAdapter = new ArrayAdapter<SshBookmark>(this,
            R.layout.item_ssh_card, R.id.ssh_card_name, mBookmarks) {

            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                if (convertView == null)
                    convertView = LayoutInflater.from(getContext())
                        .inflate(R.layout.item_ssh_card, parent, false);

                SshBookmark bm = getItem(position);
                if (bm == null) return convertView;

                ((TextView) convertView.findViewById(R.id.ssh_card_name)).setText(bm.getDisplayName());
                ((TextView) convertView.findViewById(R.id.ssh_card_detail)).setText(buildDetail(bm));

                convertView.findViewById(R.id.ssh_card_btn_connect)
                    .setOnClickListener(v -> returnConnect(bm));
                convertView.findViewById(R.id.ssh_card_btn_edit)
                    .setOnClickListener(v -> showBookmarkDialog(bm));
                convertView.findViewById(R.id.ssh_card_btn_delete)
                    .setOnClickListener(v -> confirmDeleteBookmark(bm));

                return convertView;
            }
        };

        mBookmarkList.setAdapter(mBookmarkAdapter);
        boolean empty = mBookmarks.isEmpty();
        mBookmarkList.setVisibility(empty ? View.GONE : View.VISIBLE);
        mBookmarkEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    private String buildDetail(SshBookmark bm) {
        StringBuilder sb = new StringBuilder("ssh ");
        if (bm.user != null && !bm.user.isEmpty()) sb.append(bm.user).append("@");
        sb.append(bm.host);
        if (bm.port != 22) sb.append(" -p ").append(bm.port);
        if (bm.identityFile != null && !bm.identityFile.isEmpty())
            sb.append(" -i ").append(bm.identityFile);
        return sb.toString();
    }

    private void returnConnect(SshBookmark bm) {
        Intent result = new Intent();
        result.putExtra(EXTRA_BOOKMARK_ID, bm.id);
        setResult(RESULT_OK, result);
        finish();
    }

    private void showBookmarkDialog(@Nullable SshBookmark existing) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_ssh_bookmark, null);

        EditText nameField     = view.findViewById(R.id.ssh_field_name);
        EditText hostField     = view.findViewById(R.id.ssh_field_host);
        EditText userField     = view.findViewById(R.id.ssh_field_user);
        EditText portField     = view.findViewById(R.id.ssh_field_port);
        EditText passwordField = view.findViewById(R.id.ssh_field_password);
        EditText identField    = view.findViewById(R.id.ssh_field_identity);

        if (existing != null) {
            nameField.setText(existing.name);
            hostField.setText(existing.host);
            userField.setText(existing.user);
            portField.setText(existing.port != 22 ? String.valueOf(existing.port) : "");
            passwordField.setText(existing.password);
            identField.setText(existing.identityFile);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(existing == null ? "Nueva conexión SSH" : "Editar conexión")
            .setView(view)
            .setPositiveButton("Guardar", (d, w) -> {
                String host = hostField.getText().toString().trim();
                if (host.isEmpty()) return;
                SshBookmark bm = existing != null ? existing : new SshBookmark();
                bm.name = nameField.getText().toString().trim();
                bm.host = host;
                bm.user = userField.getText().toString().trim();
                String portStr = portField.getText().toString().trim();
                try {
                    bm.port = portStr.isEmpty() ? 22 : Integer.parseInt(portStr);
                } catch (NumberFormatException e) {
                    bm.port = 22;
                }
                bm.password = passwordField.getText().toString();
                bm.identityFile = identField.getText().toString().trim();
                mManager.save(bm);
                refreshBookmarkList();
            })
            .setNegativeButton("Cancelar", null);

        if (existing != null) {
            builder.setNeutralButton("Eliminar", (d, w) ->
                new AlertDialog.Builder(this)
                    .setTitle("Eliminar conexión")
                    .setMessage("¿Eliminar \"" + existing.getDisplayName() + "\"?")
                    .setPositiveButton("Eliminar", (d2, w2) -> {
                        mManager.delete(existing.id);
                        refreshBookmarkList();
                    })
                    .setNegativeButton("Cancelar", null)
                    .show());
        }

        builder.show();
    }

    private void confirmDeleteBookmark(SshBookmark bm) {
        new AlertDialog.Builder(this)
            .setTitle("Eliminar conexión")
            .setMessage("¿Eliminar \"" + bm.getDisplayName() + "\"?")
            .setPositiveButton("Eliminar", (d, w) -> {
                mManager.delete(bm.id);
                refreshBookmarkList();
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    // =========================================================================
    // KEYS TAB
    // =========================================================================

    private void refreshKeyList() {
        mKeys = SshKeyManager.getKeys();
        mKeyAdapter = new ArrayAdapter<SshKey>(this,
            R.layout.item_ssh_key_card, R.id.key_card_name, mKeys) {

            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                if (convertView == null)
                    convertView = LayoutInflater.from(getContext())
                        .inflate(R.layout.item_ssh_key_card, parent, false);

                SshKey key = getItem(position);
                if (key == null) return convertView;

                ((TextView) convertView.findViewById(R.id.key_card_name)).setText(key.name);
                ((TextView) convertView.findViewById(R.id.key_card_type)).setText(key.keyType);

                // Show relative path: ~/.ssh/name
                ((TextView) convertView.findViewById(R.id.key_card_path))
                    .setText("~/.ssh/" + key.name);

                MaterialButton pubBtn = convertView.findViewById(R.id.key_card_btn_pubkey);
                if (key.hasPublicKey) {
                    pubBtn.setVisibility(View.VISIBLE);
                    pubBtn.setOnClickListener(v -> showPublicKey(key));
                } else {
                    pubBtn.setVisibility(View.GONE);
                }

                convertView.findViewById(R.id.key_card_btn_rename)
                    .setOnClickListener(v -> showRenameDialog(key));
                convertView.findViewById(R.id.key_card_btn_delete)
                    .setOnClickListener(v -> confirmDeleteKey(key));

                return convertView;
            }
        };

        mKeyList.setAdapter(mKeyAdapter);
        boolean empty = mKeys.isEmpty();
        mKeyList.setVisibility(empty ? View.GONE : View.VISIBLE);
        mKeyEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    private void showPublicKey(SshKey key) {
        String content = SshKeyManager.getPublicKeyContent(key);
        if (content == null) {
            Toast.makeText(this, "No se pudo leer la clave pública", Toast.LENGTH_SHORT).show();
            return;
        }

        new AlertDialog.Builder(this)
            .setTitle(key.name + ".pub")
            .setMessage(content)
            .setPositiveButton("Copiar", (d, w) -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("public key", content));
                Toast.makeText(this, "Clave pública copiada", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Cerrar", null)
            .show();
    }

    private void showRenameDialog(SshKey key) {
        EditText input = new EditText(this);
        input.setText(key.name);
        input.selectAll();

        new AlertDialog.Builder(this)
            .setTitle("Renombrar clave")
            .setView(input)
            .setPositiveButton("Renombrar", (d, w) -> {
                String newName = input.getText().toString().trim();
                if (newName.isEmpty() || newName.equals(key.name)) return;
                if (SshKeyManager.renameKey(key, newName)) {
                    refreshKeyList();
                } else {
                    Toast.makeText(this, "Error al renombrar", Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void confirmDeleteKey(SshKey key) {
        String msg = "¿Eliminar la clave \"" + key.name + "\"?";
        if (key.hasPublicKey) msg += "\nTambién se eliminará " + key.name + ".pub";

        new AlertDialog.Builder(this)
            .setTitle("Eliminar clave SSH")
            .setMessage(msg)
            .setPositiveButton("Eliminar", (d, w) -> {
                SshKeyManager.deleteKey(key);
                refreshKeyList();
                Toast.makeText(this, "Clave eliminada", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void showAddKeyDialog() {
        String[] options = {"Generar nueva clave", "Importar clave existente"};
        new AlertDialog.Builder(this)
            .setTitle("Agregar clave SSH")
            .setItems(options, (d, which) -> {
                if (which == 0) showGenerateKeyDialog();
                else showImportKeyDialog();
            })
            .show();
    }

    private void showGenerateKeyDialog() {
        if (!SshKeyManager.sshKeygenAvailable()) {
            new AlertDialog.Builder(this)
                .setTitle("openssh no instalado")
                .setMessage("Ejecuta en Termux:\n\npkg install openssh\n\nluego vuelve a intentarlo.")
                .setPositiveButton("OK", null)
                .show();
            return;
        }

        View view = LayoutInflater.from(this).inflate(R.layout.dialog_ssh_keygen, null);
        EditText nameField   = view.findViewById(R.id.keygen_field_name);
        RadioGroup typeGroup = view.findViewById(R.id.keygen_type_group);

        new AlertDialog.Builder(this)
            .setTitle("Generar clave SSH")
            .setView(view)
            .setPositiveButton("Generar", (d, w) -> {
                String name = nameField.getText().toString().trim();
                if (name.isEmpty()) {
                    Toast.makeText(this, "El nombre no puede estar vacío", Toast.LENGTH_SHORT).show();
                    return;
                }
                int checkedId = typeGroup.getCheckedRadioButtonId();
                RadioButton rb = view.findViewById(checkedId);
                String type = rb != null ? rb.getText().toString() : "ed25519";
                String passphrase = "";

                ProgressDialog progress = new ProgressDialog(this);
                progress.setMessage("Generando clave " + type.toUpperCase() + "…");
                progress.setCancelable(false);
                progress.show();

                new Thread(() -> {
                    boolean ok = SshKeyManager.generateKey(name, type, passphrase);
                    runOnUiThread(() -> {
                        progress.dismiss();
                        if (ok) {
                            refreshKeyList();
                            Toast.makeText(this, "Clave generada: " + name, Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(this, "Error al generar la clave", Toast.LENGTH_LONG).show();
                        }
                    });
                }).start();
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void showImportKeyDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_ssh_import, null);
        EditText nameField    = view.findViewById(R.id.import_field_name);
        EditText contentField = view.findViewById(R.id.import_field_content);

        new AlertDialog.Builder(this)
            .setTitle("Importar clave privada")
            .setView(view)
            .setPositiveButton("Importar", (d, w) -> {
                String name = nameField.getText().toString().trim();
                String content = contentField.getText().toString().trim();
                if (name.isEmpty() || content.isEmpty()) {
                    Toast.makeText(this, "Nombre y contenido son requeridos", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (SshKeyManager.importKey(name, content)) {
                    refreshKeyList();
                    Toast.makeText(this, "Clave importada: " + name, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Error al importar la clave", Toast.LENGTH_LONG).show();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }
}
