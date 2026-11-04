package com.termux.app.dictation;

import android.app.Application;
import android.util.Base64;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class WisprAccountTest {
    @org.robolectric.annotation.Implements(android.system.Os.class)
    public static class StrictOs {
        static File sessionFile;
        static boolean descriptorPermissionsApplied;

        @org.robolectric.annotation.Implementation
        protected static void chmod(String path, int mode) throws android.system.ErrnoException {
            if (!new File(path).exists()) throw new android.system.ErrnoException("chmod", android.system.OsConstants.ENOENT);
            try {
                Files.setPosixFilePermissions(new File(path).toPath(),
                    java.nio.file.attribute.PosixFilePermissions.fromString(mode == 0700 ? "rwx------" : "rw-------"));
            } catch (java.io.IOException error) {
                throw new android.system.ErrnoException("chmod", android.system.OsConstants.EIO);
            }
        }

        @org.robolectric.annotation.Implementation
        protected static void fchmod(java.io.FileDescriptor descriptor, int mode) throws android.system.ErrnoException {
            assertTrue(descriptor.valid());
            assertEquals(0600, mode);
            assertFalse(sessionFile.exists());
            File temporary = new File(sessionFile + ".new");
            assertTrue(temporary.isFile());
            try {
                Files.setPosixFilePermissions(temporary.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
                descriptorPermissionsApplied = true;
            } catch (java.io.IOException error) {
                throw new android.system.ErrnoException("fchmod", android.system.OsConstants.EIO);
            }
        }
    }
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final String user = UUID.randomUUID().toString();

    private JSONObject payload(long expiry) throws Exception {
        JSONObject claims = new JSONObject().put("sub", user).put("exp", expiry).put("iss", "https://api.workos.com/");
        String encoded = Base64.encodeToString(claims.toString().getBytes(StandardCharsets.UTF_8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return new JSONObject().put("access_token", "header." + encoded + ".signature").put("refresh_token", "test-refresh");
    }

    private WisprAccount savedAccount(JSONObject claims) throws Exception {
        File file = temporary.newFile();
        String encoded = Base64.encodeToString(claims.toString().getBytes(StandardCharsets.UTF_8),
            Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        // Existing installations have no separately saved email or profile fields.
        JSONObject session = WisprAccount.session(new JSONObject().put("access_token", "header." + encoded + ".signature"));
        Files.write(file.toPath(), session.toString().getBytes(StandardCharsets.UTF_8));
        return new WisprAccount(file, (url, request) -> { fail("Identity display must not make network requests"); return null; });
    }

    @Test public void existingSessionDisplaysItsEmailAndProfileNameEvenWhenExpired() throws Exception {
        WisprAccount account = savedAccount(new JSONObject().put("sub", user).put("exp", 1)
            .put("email", "person@example.test").put("user_metadata", new JSONObject().put("full_name", "Test Person")));
        assertEquals("Test Person\nperson@example.test", account.accountDetails());
    }

    @Test public void emailOnlyAccountDoesNotInventAName() throws Exception {
        WisprAccount account = savedAccount(new JSONObject().put("sub", user).put("email", "person@example.test"));
        assertEquals("person@example.test", account.accountDetails());
    }

    @Test public void accountWithoutEmailDisplaysItsActualSubject() throws Exception {
        WisprAccount account = savedAccount(new JSONObject().put("sub", "user_workos_example"));
        assertEquals("Account ID: user_workos_example", account.accountDetails());
    }

    @Test public void missingOrInvalidAccountNeverDisplaysCredentials() throws Exception {
        File file = temporary.newFile();
        Files.write(file.toPath(), new JSONObject().put("access_token", "invalid-secret-token")
            .put("refresh_token", "secret-refresh").toString().getBytes(StandardCharsets.UTF_8));
        WisprAccount account = new WisprAccount(file, (url, request) -> { fail(); return null; });
        assertEquals("Account identity unavailable", account.accountDetails());
        account.signOut();
        assertEquals("Account identity unavailable", account.accountDetails());
    }

    @Test @Config(sdk = 33, shadows = StrictOs.class) public void successfulDeviceLoginStoresAccountAndCanBeSignedOut() throws Exception {
        File file = new File(temporary.getRoot(), "private/session.json");
        StrictOs.sessionFile = file;
        StrictOs.descriptorPermissionsApplied = false;
        JSONObject complete = payload(System.currentTimeMillis() / 1000 + 3600).put("status", "complete");
        WisprAccount account = new WisprAccount(file, (url, request) -> {
            assertTrue(url.startsWith("https://api.wisprflow.ai/device/poll?device_code="));
            assertNull(request);
            return complete;
        });
        assertFalse(account.hasSession());
        WisprAccount.Login login = account.beginLogin();
        assertTrue(login.url.startsWith("https://wisprflow.ai/login?device_code="));
        account.completeLogin(login, () -> false);
        assertTrue(StrictOs.descriptorPermissionsApplied);
        assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file.toPath()));
        assertEquals(user, account.credentials().userId);
        assertTrue(account.hasSession());
        WisprAccount reopened = new WisprAccount(file, (url, request) -> {
            fail("Saved account must survive reopening without a new login"); return null;
        });
        assertEquals(user, reopened.credentials().userId);
        account.signOut();
        assertFalse(file.exists());
        assertFalse(account.hasSession());
    }

    @Test public void canceledSignInDoesNotWriteCredentials() throws Exception {
        File file = new File(temporary.getRoot(), "session.json");
        WisprAccount account = new WisprAccount(file, (url, request) -> { fail("No request expected"); return null; });
        WisprAccount.Login login = account.beginLogin();
        try { account.completeLogin(login, () -> true); fail(); }
        catch (java.io.IOException expected) { }
        assertFalse(file.exists());
    }

    @Test public void signOutInvalidatesAnEarlierLogin() throws Exception {
        WisprAccount account = new WisprAccount(new File(temporary.getRoot(), "session.json"),
            (url, request) -> { fail("Stale login must not poll"); return null; });
        WisprAccount.Login login = account.beginLogin();
        account.signOut();
        try { account.completeLogin(login, () -> false); fail(); }
        catch (java.io.IOException expected) { }
    }

    @Test public void expiredSessionRefreshesThroughTheNormalWorkOsFlow() throws Exception {
        File file = temporary.newFile("session.json");
        Files.write(file.toPath(), WisprAccount.session(payload(1)).toString().getBytes(StandardCharsets.UTF_8));
        JSONObject renewed = payload(System.currentTimeMillis() / 1000 + 3600);
        WisprAccount account = new WisprAccount(file, (url, request) -> {
            assertEquals("https://api.workos.com/user_management/authenticate", url);
            assertEquals("refresh_token", request.getString("grant_type"));
            assertEquals("test-refresh", request.getString("refresh_token"));
            return renewed;
        });
        assertEquals(renewed.getString("access_token"), account.credentials().accessToken);
    }

    @Test public void logoutDuringRefreshCannotRestoreTheOldAccount() throws Exception {
        File file = temporary.newFile("session.json");
        Files.write(file.toPath(), WisprAccount.session(payload(1)).toString().getBytes(StandardCharsets.UTF_8));
        WisprAccount[] reference = new WisprAccount[1];
        reference[0] = new WisprAccount(file, (url, request) -> {
            reference[0].signOut();
            return payload(System.currentTimeMillis() / 1000 + 3600);
        });
        try { reference[0].credentials(); fail(); }
        catch (java.io.IOException expected) { }
        assertFalse(file.exists());
    }

    @Test public void invalidTokensAreRejectedWithoutSavingThem() throws Exception {
        File file = new File(temporary.getRoot(), "session.json");
        WisprAccount account = new WisprAccount(file, (url, request) -> new JSONObject()
            .put("status", "complete").put("access_token", "invalid-secret-token"));
        try { account.completeLogin(account.beginLogin(), () -> false); fail(); }
        catch (java.io.IOException error) { assertFalse(error.getMessage().contains("invalid-secret-token")); }
        assertFalse(file.exists());
    }
}
