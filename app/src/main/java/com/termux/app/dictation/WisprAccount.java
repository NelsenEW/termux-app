package com.termux.app.dictation;

import android.content.Context;
import android.system.Os;
import android.util.AtomicFile;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

public final class WisprAccount {
    private static final String API = "https://api.wisprflow.ai";
    private static final String WORKOS_CLIENT = "client_01JEQ2G2M8BTPMXB7GS1WJA4X5";
    private final File file;
    private final Http http;
    private long generation;

    interface Http { JSONObject request(String url, JSONObject payload) throws Exception; }

    public static final class Credentials {
        public final String accessToken, userId;
        Credentials(String accessToken, String userId) { this.accessToken = accessToken; this.userId = userId; }
    }

    public static final class Login {
        private final String code;
        private final long generation;
        public final String url;
        Login(String code, long generation) {
            this.code = code;
            this.generation = generation;
            url = "https://wisprflow.ai/login?device_code=" + code + "&workos_capable=true&client=android&provider=google";
        }
    }

    public WisprAccount(Context context) {
        this(new File(context.getNoBackupFilesDir(), "wispr/session.json"), WisprAccount::request);
    }

    WisprAccount(File file, Http http) { this.file = file; this.http = http; }

    public synchronized boolean hasSession() {
        try { return !read().optString("access_token").isEmpty(); }
        catch (Exception error) { return false; }
    }

    /** Display the saved account identity without refreshing or exposing its credentials. */
    public synchronized String accountDetails() {
        try {
            JSONObject saved = read();
            JSONObject claims = claims(saved.optString("access_token"));
            String email = claims.optString("email").trim();
            JSONObject metadata = claims.optJSONObject("user_metadata");
            if (email.isEmpty() && metadata != null) email = metadata.optString("email").trim();
            String name = metadata == null ? "" : metadata.optString("full_name", metadata.optString("name")).trim();
            if (name.isEmpty()) name = claims.optString("name").trim();
            if (!email.isEmpty()) return name.isEmpty() ? email : name + "\n" + email;
            // Older tokens may contain only a stable subject. Never substitute the raw token.
            String subject = claims.optString("sub").trim();
            return subject.isEmpty() ? "Account identity unavailable" : "Account ID: " + subject;
        } catch (Exception error) { return "Account identity unavailable"; }
    }

    private static JSONObject claims(String token) throws IOException {
        String[] parts = token.split("\\.");
        if (parts.length < 2) throw new IOException("Wispr returned an invalid account token");
        try { return new JSONObject(new String(Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_WRAP), StandardCharsets.UTF_8)); }
        catch (Exception error) { throw new IOException("Wispr returned an invalid account token"); }
    }

    public synchronized Login beginLogin() { return new Login(UUID.randomUUID().toString(), ++generation); }

    public void completeLogin(Login login, BooleanSupplier canceled) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(10);
        while (System.nanoTime() < deadline && !canceled.getAsBoolean()) {
            synchronized (this) {
                if (generation != login.generation) throw new IOException("Sign-in canceled");
            }
            JSONObject payload = http.request(API + "/device/poll?device_code=" + login.code, null);
            String status = payload.optString("status", "pending");
            if (status.equals("complete")) {
                JSONObject candidate = session(payload);
                synchronized (this) {
                    if (generation != login.generation || canceled.getAsBoolean()) throw new IOException("Sign-in canceled");
                    write(candidate);
                }
                return;
            }
            if (!status.equals("pending")) throw new IOException("Wispr sign-in expired. Please try again");
            Thread.sleep(2000);
        }
        throw new IOException(canceled.getAsBoolean() ? "Sign-in canceled" : "Wispr sign-in timed out");
    }

    public Credentials credentials() throws Exception {
        JSONObject current;
        long expectedGeneration;
        synchronized (this) { current = read(); expectedGeneration = generation; }
        if (current.optLong("expires_at") <= System.currentTimeMillis() / 1000 + 60) {
            String refresh = current.optString("refresh_token", "");
            if (refresh.isEmpty() || !current.optString("issuer").contains("workos"))
                throw new IOException("Please sign in to Wispr again");
            JSONObject request = new JSONObject().put("grant_type", "refresh_token")
                .put("client_id", WORKOS_CLIENT).put("refresh_token", refresh);
            JSONObject renewed = session(http.request("https://api.workos.com/user_management/authenticate", request));
            synchronized (this) {
                if (generation != expectedGeneration) throw new IOException("Wispr account changed. Please try again");
                write(renewed);
            }
            current = renewed;
        }
        String token = current.optString("access_token");
        String user = current.optString("user_id");
        if (token.isEmpty() || user.isEmpty()) throw new IOException("Please sign in to Wispr");
        return new Credentials(token, user);
    }

    public synchronized void signOut() { generation++; new AtomicFile(file).delete(); }

    static JSONObject session(JSONObject payload) throws Exception {
        String token = payload.optString("access_token");
        if (token.isEmpty()) throw new IOException("Wispr returned no account token");
        JSONObject claims = claims(token);
        String user;
        try { user = UUID.fromString(claims.optString("sub")).toString(); }
        catch (IllegalArgumentException error) { user = new UUID(0, 0).toString(); }
        return new JSONObject().put("access_token", token)
            .put("refresh_token", payload.optString("refresh_token", ""))
            .put("expires_at", claims.optLong("exp", System.currentTimeMillis() / 1000 + 300))
            .put("issuer", claims.optString("iss")).put("user_id", user);
    }

    private JSONObject read() throws Exception {
        try (FileInputStream input = new AtomicFile(file).openRead()) {
            return new JSONObject(new String(readBounded(input), StandardCharsets.UTF_8));
        } catch (java.io.FileNotFoundException error) { throw new IOException("Please sign in to Wispr"); }
        catch (org.json.JSONException error) { throw new IOException("Saved Wispr sign-in is invalid. Please sign in again"); }
    }

    private void write(JSONObject session) throws Exception {
        File directory = file.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot save Wispr sign-in");
        Os.chmod(directory.getAbsolutePath(), 0700);
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream output = null;
        try {
            output = atomic.startWrite();
            Os.fchmod(output.getFD(), 0600);
            output.write(session.toString().getBytes(StandardCharsets.UTF_8));
            atomic.finishWrite(output);
        } catch (Exception error) {
            atomic.failWrite(output);
            throw error;
        }
    }

    private static JSONObject request(String address, JSONObject payload) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setRequestProperty("Content-Type", "application/json");
        try {
            if (payload != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(body.length);
                try (java.io.OutputStream out = connection.getOutputStream()) { out.write(body); }
            }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("Wispr sign-in request failed (HTTP " + code + ")");
            try (InputStream in = connection.getInputStream()) {
                byte[] bytes = readBounded(in);
                return bytes.length == 0 ? new JSONObject() : new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            }
        } catch (org.json.JSONException error) { throw new IOException("Wispr returned an invalid account response"); }
        finally { connection.disconnect(); }
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (out.size() + count > 1024 * 1024) throw new IOException("Wispr account response is too large");
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }
}
