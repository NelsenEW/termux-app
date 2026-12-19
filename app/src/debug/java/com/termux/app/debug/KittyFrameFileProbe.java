package com.termux.app.debug;

import com.termux.shared.termux.terminal.TermuxTerminalSessionClientBase;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.json.JSONObject;

/** On-device check of the same private file path and client policy used by Kitty. */
public final class KittyFrameFileProbe {
    public static void main(String[] args) throws Exception {
        TermuxTerminalSessionClientBase client = new TermuxTerminalSessionClientBase();
        File root = client.getKittyImageFileDirectory();
        String suffix = android.os.Process.myPid() + "-999-0-0.rgba";
        File frame = new File(root, "terminal-browser-" + suffix);
        File patch = new File(root, "tty-graphics-protocol-px-" + suffix);
        ByteArrayOutputStream replies = new ByteArrayOutputStream();
        TerminalOutput output = new TerminalOutput() {
            public void write(byte[] b, int o, int n) { replies.write(b, o, n); }
            public void titleChanged(String a, String b) {}
            public void onCopyTextToClipboard(String s) {}
            public void onPasteTextFromClipboard() {}
            public void onBell() {}
            public void onColorsChanged() {}
        };
        TerminalEmulator terminal = new TerminalEmulator(output, 10, 5, 2, 2, 100, client);
        try {
            for (File file : new File[]{frame, patch}) {
                try (FileOutputStream data = new FileOutputStream(file)) {
                    data.write(new byte[]{40, 90, (byte) 160, (byte) 255});
                }
            }
            String reusable = probe(terminal, replies, frame, "f");
            String temporary = probe(terminal, replies, patch, "t");
            boolean ok = reusable.contains("OK") && temporary.contains("OK") &&
                frame.isFile() && !patch.exists();
            System.out.println(new JSONObject().put("ok", ok)
                .put("private_directory", root.getCanonicalPath())
                .put("reusable", reusable).put("temporary", temporary)
                .put("reusable_kept", frame.isFile()).put("temporary_removed", !patch.exists()));
            if (!ok) throw new IllegalStateException("File transport probe failed");
        } finally {
            frame.delete(); patch.delete();
        }
    }

    private static String probe(TerminalEmulator terminal, ByteArrayOutputStream replies,
                                File file, String medium) {
        replies.reset();
        byte[] command = ("\033_Ga=q,t=" + medium + ",f=32,s=1,v=1,i=300;" +
            Base64.getEncoder().encodeToString(file.getAbsolutePath().getBytes(StandardCharsets.UTF_8)) +
            "\033\\").getBytes(StandardCharsets.UTF_8);
        terminal.append(command, command.length);
        return replies.toString();
    }
}
