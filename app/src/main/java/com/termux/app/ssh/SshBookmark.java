package com.termux.app.ssh;

public class SshBookmark {

    public String id;
    public String name;
    public String host;
    public String user;
    public int port;
    public String identityFile;
    public String password;

    public SshBookmark() {
        this.port = 22;
        this.user = "";
        this.identityFile = "";
        this.password = "";
    }

    /** Build the ssh command string to write to the terminal. */
    public String buildSshCommand() {
        StringBuilder cmd = new StringBuilder();
        if (password != null && !password.trim().isEmpty()) {
            boolean sshpassInstalled = new java.io.File(
                com.termux.shared.termux.TermuxConstants.TERMUX_BIN_PREFIX_DIR_PATH + "/sshpass"
            ).exists();
            if (!sshpassInstalled) {
                cmd.append("pkg install -y sshpass && ");
            }
            cmd.append("sshpass -p '")
               .append(password.replace("'", "'\\''"))
               .append("' ");
        }
        cmd.append("ssh");
        if (user != null && !user.trim().isEmpty()) {
            cmd.append(" ").append(user.trim()).append("@").append(host.trim());
        } else {
            cmd.append(" ").append(host.trim());
        }
        if (port != 22) {
            cmd.append(" -p ").append(port);
        }
        if (identityFile != null && !identityFile.trim().isEmpty()) {
            cmd.append(" -i ").append(identityFile.trim());
        }
        return cmd.toString();
    }

    public String getDisplayName() {
        if (name != null && !name.trim().isEmpty()) return name.trim();
        if (user != null && !user.trim().isEmpty()) return user.trim() + "@" + host.trim();
        return host.trim();
    }
}
