package com.termux.app.ssh;

public class SshKey {
    public String name;          // filename (e.g. "id_ed25519")
    public String path;          // absolute path to private key
    public boolean hasPublicKey; // whether path + ".pub" exists
    public String keyType;       // "RSA", "ED25519", "ECDSA", etc.
}
