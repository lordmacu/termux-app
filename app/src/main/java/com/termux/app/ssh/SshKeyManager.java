package com.termux.app.ssh;

import com.termux.shared.termux.TermuxConstants;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SshKeyManager {

    public static final String SSH_DIR_PATH =
        TermuxConstants.TERMUX_HOME_DIR_PATH + "/.ssh";

    private static final Set<String> EXCLUDED = new HashSet<>(Arrays.asList(
        "known_hosts", "known_hosts.old", "config",
        "authorized_keys", "environment"
    ));

    public static List<SshKey> getKeys() {
        List<SshKey> keys = new ArrayList<>();
        File sshDir = new File(SSH_DIR_PATH);
        if (!sshDir.exists() || !sshDir.isDirectory()) return keys;

        File[] files = sshDir.listFiles();
        if (files == null) return keys;

        for (File f : files) {
            if (!f.isFile()) continue;
            String name = f.getName();
            if (name.endsWith(".pub")) continue;
            if (EXCLUDED.contains(name)) continue;

            SshKey key = new SshKey();
            key.name = name;
            key.path = f.getAbsolutePath();
            key.hasPublicKey = new File(key.path + ".pub").exists();
            key.keyType = detectKeyType(f, key.hasPublicKey);
            keys.add(key);
        }
        return keys;
    }

    /** Tries to detect key type from .pub first, then private key header. */
    private static String detectKeyType(File privateKey, boolean hasPub) {
        if (hasPub) {
            try (BufferedReader r = new BufferedReader(
                    new FileReader(privateKey.getAbsolutePath() + ".pub"))) {
                String line = r.readLine();
                if (line != null) {
                    if (line.startsWith("ssh-rsa"))     return "RSA";
                    if (line.startsWith("ssh-ed25519")) return "ED25519";
                    if (line.startsWith("ecdsa-sha2"))  return "ECDSA";
                    if (line.startsWith("ssh-dss"))     return "DSA";
                }
            } catch (IOException ignored) {}
        }
        try (BufferedReader r = new BufferedReader(new FileReader(privateKey))) {
            String line = r.readLine();
            if (line != null) {
                if (line.contains("RSA"))    return "RSA";
                if (line.contains("EC"))     return "ECDSA";
                if (line.contains("DSA"))    return "DSA";
                if (line.contains("OPENSSH")) return "OpenSSH";
            }
        } catch (IOException ignored) {}
        return "Desconocido";
    }

    public static String getPublicKeyContent(SshKey key) {
        File pubFile = new File(key.path + ".pub");
        if (!pubFile.exists()) return null;
        try (BufferedReader r = new BufferedReader(new FileReader(pubFile))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append("\n");
            return sb.toString().trim();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Generates a new key pair using ssh-keygen.
     * Runs synchronously — call from a background thread.
     *
     * @param name       filename (e.g. "id_ed25519")
     * @param type       key type: "ed25519" or "rsa"
     * @param passphrase passphrase or empty string for no passphrase
     * @return true on success
     */
    public static boolean generateKey(String name, String type, String passphrase) {
        File sshDir = new File(SSH_DIR_PATH);
        sshDir.mkdirs();
        File keyFile = new File(sshDir, name);

        // Remove existing key to avoid the interactive "Overwrite (y/n)?" prompt
        if (keyFile.exists()) keyFile.delete();
        new File(keyFile.getAbsolutePath() + ".pub").delete();

        String keygen = TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/ssh-keygen";
        String[] cmd = {
            keygen,
            "-t", type.toLowerCase(),
            "-f", keyFile.getAbsolutePath(),
            "-N", "",
            "-C", name
        };
        try {
            Process p = Runtime.getRuntime().exec(cmd);
            return p.waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    /**
     * Imports an existing private key by writing content to ~/.ssh/name.
     * Sets permissions to 600 (owner read/write only).
     */
    public static boolean importKey(String name, String content) {
        File sshDir = new File(SSH_DIR_PATH);
        sshDir.mkdirs();
        File keyFile = new File(sshDir, name);
        try (FileWriter fw = new FileWriter(keyFile)) {
            fw.write(content.trim() + "\n");
        } catch (IOException e) {
            return false;
        }
        // chmod 600
        keyFile.setReadable(false, false);
        keyFile.setReadable(true, true);
        keyFile.setWritable(false, false);
        keyFile.setWritable(true, true);
        keyFile.setExecutable(false, false);
        return true;
    }

    /** Renames a key (and its .pub if present). */
    public static boolean renameKey(SshKey key, String newName) {
        File oldFile = new File(key.path);
        File newFile = new File(SSH_DIR_PATH, newName);
        boolean ok = oldFile.renameTo(newFile);
        if (ok && key.hasPublicKey) {
            new File(key.path + ".pub")
                .renameTo(new File(SSH_DIR_PATH, newName + ".pub"));
        }
        return ok;
    }

    /** Deletes a key and its .pub if present. */
    public static boolean deleteKey(SshKey key) {
        new File(key.path).delete();
        if (key.hasPublicKey) new File(key.path + ".pub").delete();
        return true;
    }

    public static boolean sshKeygenAvailable() {
        return new File(TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/ssh-keygen").exists();
    }
}
