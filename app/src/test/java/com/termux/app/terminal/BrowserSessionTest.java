package com.termux.app.terminal;

import android.app.Application;
import androidx.drawerlayout.widget.DrawerLayout;
import com.termux.app.TermuxActivity;
import com.termux.app.TermuxService;
import com.termux.shared.shell.command.ExecutionCommand;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.shell.command.runner.terminal.TermuxSession;
import com.termux.shared.termux.shell.command.runner.terminal.TermuxSession.TermuxSessionClient;
import com.termux.terminal.TerminalSession;
import java.io.File;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class,
    shadows = {BrowserSessionTest.ActivityShadow.class, BrowserSessionTest.ServiceShadow.class})
public class BrowserSessionTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private TermuxActivity activity;
    private RecordingClient client;
    private File launcher;

    @Implements(TermuxActivity.class)
    public static class ActivityShadow extends org.robolectric.shadows.ShadowActivity {
        static TermuxService service;
        static String toast;
        @Implementation public TermuxService getTermuxService() { return service; }
        @Implementation public DrawerLayout getDrawer() {
            return new DrawerLayout(org.robolectric.RuntimeEnvironment.getApplication());
        }
        @Implementation public void showToast(String text, boolean longDuration) { toast = text; }
    }
    private static class RecordingClient extends TermuxTerminalSessionActivityClient {
        TerminalSession selected;
        RecordingClient(TermuxActivity activity) { super(activity); }
        @Override public void setCurrentSession(TerminalSession session) { selected = session; }
    }
    @Implements(TermuxService.class)
    public static class ServiceShadow extends org.robolectric.shadows.ShadowService {
        static final List<TermuxSession> sessions = new ArrayList<>();
        static int launches;
        static String executable, cwd, name;
        static String[] arguments;
        static String stdin;
        static boolean failsafe;
        @Implementation public List<TermuxSession> getTermuxSessions() { return sessions; }
        @Implementation public int getTermuxSessionsSize() { return sessions.size(); }
        @Implementation public TermuxSession createTermuxSession(String path, String[] args,
                String input, String directory, boolean failSafe, String title) {
            launches++;
            executable=path; arguments=args; stdin=input; cwd=directory; failsafe=failSafe; name=title;
            TermuxSession result = session(path, title);
            sessions.add(result);
            return result;
        }
    }
    private static TermuxSession session(String executable, String name) {
        try {
            TerminalSession terminal = new TerminalSession("/bin/sh", "/", new String[0],
                new String[0], 100, null);
            terminal.mSessionName = name;
            ExecutionCommand command = new ExecutionCommand(1, executable, null, null, "/", "terminal-session", false);
            Constructor<TermuxSession> constructor = TermuxSession.class.getDeclaredConstructor(
                TerminalSession.class, ExecutionCommand.class, TermuxSessionClient.class, boolean.class);
            constructor.setAccessible(true);
            return constructor.newInstance(terminal, command, null, false);
        } catch (Exception error) { throw new AssertionError(error); }
    }

    @Before public void prepare() throws Exception {
        activity = Robolectric.buildActivity(TermuxActivity.class).get();
        activity.setTheme(android.R.style.Theme_Material);
        ActivityShadow.service = Robolectric.buildService(TermuxService.class).get();
        ActivityShadow.toast = null;
        ServiceShadow.sessions.clear();
        ServiceShadow.launches = 0;
        client = new RecordingClient(activity);
        launcher = temporary.newFile("browser launcher;literal");
        assertTrue(launcher.setExecutable(true));
    }

    @Test public void createsDedicatedLocalSessionWithoutShellInputOrArguments() {
        TermuxSession ssh = session("/bin/ssh", "SSH");
        ServiceShadow.sessions.add(ssh);
        client.openBrowser(launcher);
        assertEquals(1, ServiceShadow.launches);
        assertEquals(launcher.getAbsolutePath(), ServiceShadow.executable);
        assertNull(ServiceShadow.arguments);
        assertNull(ServiceShadow.stdin);
        assertEquals(TermuxConstants.TERMUX_HOME_DIR_PATH, ServiceShadow.cwd);
        assertFalse(ServiceShadow.failsafe);
        assertEquals("Browser", ServiceShadow.name);
        assertEquals(2, ServiceShadow.sessions.size());
        assertNotSame(ssh.getTerminalSession(), client.selected);
    }

    @Test public void reusesMatchingExecutableDespiteRenameOrSessionLimit() {
        TermuxSession browser = session(launcher.getAbsolutePath(), "Renamed");
        ServiceShadow.sessions.add(browser);
        for (int i=0;i<7;i++) ServiceShadow.sessions.add(session("/bin/sh", "Browser"));
        client.openBrowser(launcher);
        assertEquals(0, ServiceShadow.launches);
        assertSame(browser.getTerminalSession(), client.selected);
    }

    @Test public void exitedBrowserIsNotReused() throws Exception {
        TermuxSession browser = session(launcher.getAbsolutePath(), "Browser");
        java.lang.reflect.Field pid = TerminalSession.class.getDeclaredField("mShellPid");
        pid.setAccessible(true);
        pid.setInt(browser.getTerminalSession(), -1);
        ServiceShadow.sessions.add(browser);
        client.openBrowser(launcher);
        assertEquals(1, ServiceShadow.launches);
        assertNotSame(browser.getTerminalSession(), client.selected);
    }

    @Test public void browserTitleAloneDoesNotClaimAnotherSession() {
        ServiceShadow.sessions.add(session("/bin/ssh", "Browser"));
        client.openBrowser(launcher);
        assertEquals(1, ServiceShadow.launches);
    }

    @Test public void missingOrNonExecutableLauncherReportsSetupAndLeavesSessions() {
        assertTrue(launcher.delete());
        client.openBrowser(launcher);
        assertEquals(0, ServiceShadow.launches);
        assertNull(client.selected);
        assertTrue(ActivityShadow.toast.contains("terminal-browser-local"));
        try { assertTrue(launcher.createNewFile()); } catch (Exception error) { throw new AssertionError(error); }
        assertTrue(launcher.setExecutable(false));
        client.openBrowser(launcher);
        assertEquals(0, ServiceShadow.launches);
    }

    @Test public void fullSessionListDoesNotLaunchOrReplaceExistingSessions() {
        for (int i=0;i<8;i++) ServiceShadow.sessions.add(session("/bin/sh", "Shell"));
        client.openBrowser(launcher);
        assertEquals(0, ServiceShadow.launches);
        assertEquals(8, ServiceShadow.sessions.size());
        assertNotNull(ShadowAlertDialog.getLatestAlertDialog());
    }
}
