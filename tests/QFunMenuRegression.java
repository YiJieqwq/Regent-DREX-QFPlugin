import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.view.View;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import static org.junit.Assert.*;

/*
 * Run with JUnitCore, Robolectric 4.14.1, its Android/AndroidX runtime and
 * BeanShell 2.0b6. Pass -Dplugin.source=... to check an extracted package.
 * Tests drive the registered QFun callbacks and actual Android views.
 */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {28, 35}, qualifiers = "zh-rCN-w390dp-h780dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class QFunMenuRegression extends QFunRegression {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    public static class MenuHost extends Host {
        Activity foreground;
        boolean checkLookupThread;
        final List<String> notices = new CopyOnWriteArrayList<>();
        public Activity getNowActivity() { return foreground; }
        public void toast(Object value) { notices.add(value.toString()); }
        @Override public Object getMemberInfo(String group, String user) {
            if (checkLookupThread && Looper.myLooper() == Looper.getMainLooper())
                throw new AssertionError("QQ lookup on UI thread");
            return super.getMemberInfo(group, user);
        }
    }
    final MenuHost device = new MenuHost();
    ActivityController<Activity> controller;
    Activity activity;

    @Before public void openHost() throws Exception {
        controller = Robolectric.buildActivity(Activity.class);
        activity = controller.get();
        activity.setTheme(android.R.style.Theme);
        controller.setup();
        device.foreground = activity;
        host = device;
        source = System.getProperty("plugin.source", "plugin/main.java");
        dataDirectory = temp.newFolder().toPath();
        Files.copy(Path.of(source).resolveSibling("messages.json"), dataDirectory.resolve("messages.json"));
        super.start();
    }
    @After public void closeHost() throws Exception {
        if (script != null) call("unLoadPlugin");
        ShadowLooper.idleMainLooper();
        controller.pause().stop().destroy();
    }
    void drain() throws Exception {
        ((ExecutorService)interpreter.get("menuWorker")).submit(() -> {}).get(8, TimeUnit.SECONDS);
        ShadowLooper.idleMainLooper();
    }
    Dialog current() throws Exception {
        drain();
        Dialog d = ShadowDialog.getLatestDialog();
        assertTrue("no open dialog, log=" + host.errors + ", notices=" + device.notices, d != null && d.isShowing());
        return d;
    }
    Dialog home(String group) throws Exception {
        call(host.floatingMenus.get("群管菜单"), 2, group, "测试群");
        return current();
    }
    Dialog member(String group, String user) throws Exception {
        Msg msg = new Msg(); msg.peerUin = group; msg.userUin = user;
        call(host.messageMenus.get("管理此成员"), msg);
        return current();
    }
    static View view(Dialog d, String tag) {
        View v = d.getWindow().getDecorView().findViewWithTag(tag);
        assertNotNull("missing " + tag, v);
        return v;
    }
    static String text(Dialog d, String tag) { return ((TextView)view(d, tag)).getText().toString(); }
    static boolean checked(Dialog d, String key) { return ((Switch)view(d, key)).isChecked(); }
    Dialog pick(Dialog d, String tag) throws Exception {
        View item = view(d, tag);
        assertTrue(tag, item.isClickable());
        item.performClick();
        assertSame("navigation should retain the window", d, current());
        return d;
    }

    @Test public void registerEnableToggleAndReadLists() throws Exception {
        for (String name : List.of("MenuPage", "GroupMenu", "MenuColors")) {
            Class<?> type = (Class<?>)interpreter.eval(name + ".class");
            assertFalse("primitive array field breaks QFun class initialization", Arrays.stream(type.getDeclaredFields())
                .anyMatch(field -> field.getType().isArray() && field.getType().getComponentType().isPrimitive()));
        }
        assertEquals(0, host.messageMenuTypes.get("管理此成员").length);
        call(host.floatingMenus.get("群管菜单"), 1, A, "私聊");
        Msg invalid = new Msg(); invalid.peerUin = A; invalid.userUin = "0";
        call(host.messageMenus.get("管理此成员"), invalid);
        device.foreground = null;
        call(host.floatingMenus.get("群管菜单"), 2, A, "测试群");
        assertTrue(device.notices.get(0).contains("群聊"));
        assertTrue(device.notices.get(1).contains("发送者"));
        assertTrue(device.notices.get(2).contains("重新打开"));
        device.foreground = activity;
        post(A, MEMBER, "/menu");
        assertNull(ShadowDialog.getLatestDialog());
        assertTrue(host.replies.isEmpty());

        Dialog d = home(A);
        assertEquals("群管菜单", text(d, "title"));
        assertEquals("已停用", text(d, "status"));
        assertTrue(text(d, "group").contains("测试群") && text(d, "group").contains(A));
        assertNull(d.getWindow().getDecorView().findViewWithTag("vote"));
        pick(d, "/on");
        assertEquals("已启用", text(d, "status"));
        int row = 0;
        for (String key : List.of("muteonat", "autoban", "selftitle", "unmutedelegate", "unbandelegate", "vote", "voterecall")) {
            Switch sw = (Switch)view(d, key);
            assertFalse(sw.isChecked());
            assertEquals(row, ((android.view.ViewGroup)sw.getParent()).indexOfChild(sw));
            row += 2;
        }
        View first = view(d, "autoban");
        pick(d, "autoban");
        assertSame(first, view(d, "autoban"));
        assertTrue(checked(d, "autoban"));
        assertFalse((boolean)call("isEnabled", B, "autoban"));
        for (String key : List.of("unbandelegate", "voterecall")) {
            pick(d, key);
            assertTrue(checked(d, key));
            assertTrue((boolean)call("isEnabled", A, key));
            assertFalse((boolean)call("isEnabled", B, key));
        }
        pick(d, "vote");
        // A drag changes Switch.checked even when Android never calls performClick.
        ((Switch)view(d, "selftitle")).setChecked(true);
        drain();
        assertTrue((boolean)call("isEnabled", A, "selftitle"));
        post(A, MEMBER, "/vote kick " + TARGET);
        int chatReplies = host.replies.size();
        pick(d, "vote");
        assertFalse(hasVote(A));
        assertFalse(checked(d, "vote"));

        host.mutes.put(A, List.of(new Muted(OTHER, 55)));
        pick(d, "lists"); pick(d, "/mute list");
        assertTrue(text(d, "message").contains(OTHER));
        pick(d, "lists");
        host.muteListUnavailable = true;
        pick(d, "/mute list");
        assertTrue(text(d, "message").contains("暂时无法读取"));
        host.muteListUnavailable = false;
        pick(d, "lists"); pick(d, "/ban list");
        assertTrue(text(d, "message").contains("为空"));
        pick(d, "lists"); pick(d, "/admin list");
        assertFalse(text(d, "message").isEmpty());
        pick(d, "lists"); pick(d, "/vote status");
        assertTrue(text(d, "message").contains("投票已关闭"));
        pick(d, "lists"); pick(d, "home");
        view(d, "完成").performClick();
        drain();
        assertFalse(d.isShowing());
        assertEquals(chatReplies, host.replies.size());
        d = home(A);
        assertTrue(checked(d, "autoban"));
        assertTrue(checked(d, "unbandelegate"));
        assertTrue(checked(d, "voterecall"));
        pick(d, "disable"); pick(d, "home");
        assertTrue((boolean)call("isSessionEnabled", A));
        pick(d, "disable"); pick(d, "/off");
        assertFalse((boolean)call("isSessionEnabled", A));
        assertEquals("已停用", text(d, "status"));
        assertTrue(host.errors.toString(), host.errors.isEmpty());
    }

    @Test public void openMenusKeepTheirActionsWhenChatCommandsAreRenamed() throws Exception {
        Dialog d = home(A); pick(d, "/on");
        Dialog m = member(A, TARGET); pick(m, "duration");
        Path config = dataDirectory.resolve("messages.json");
        JSONObject settings = new JSONObject(Files.readString(config));
        JSONObject commands = settings.getJSONObject("commands");
        commands.put("on", "/开启").put("off", "/停用").put("toggle", "/切换");
        commands.put("mute", "/禁言").put("kick", "/mute");
        Files.writeString(config, settings.toString());
        post(A, OWNER, "/reload");
        assertEquals("/禁言", call("cmd", "mute"));
        assertEquals("/mute", call("cmd", "kick"));

        // This view was built before /mute became the chat command for kicking.
        pick(m, "/mute " + TARGET + " 10m");
        effects("mute " + A + " " + TARGET + " 600");
        assertTrue(text(m, "message").contains(TARGET));
        // Opening the panel also refreshes a file edit made without another chat command.
        settings.getJSONObject("features").getJSONObject("voterecall").put("name", "更新同一条投票消息");
        Thread.sleep(1100); // Configuration reads are polled at most once per second.
        Files.writeString(config, settings.toString());
        d = home(A);
        assertTrue(text(d, "voterecall").contains("更新同一条投票消息"));
        d = home(B); pick(d, "/on");
        assertEquals("已启用", text(d, "status"));
        pick(d, "voterecall");
        assertTrue((boolean)call("isEnabled", B, "voterecall"));
        pick(d, "disable"); pick(d, "/off");
        assertEquals("已停用", text(d, "status"));
        assertTrue(host.errors.toString(), host.errors.isEmpty());
    }

    @Test public void consecutiveSwitchChangesFinishBeforeClose() throws Exception {
        Dialog d = home(A); pick(d, "/on");
        CountDownLatch release = new CountDownLatch(1);
        ((ExecutorService)interpreter.get("menuWorker")).submit(() -> release.await(5, TimeUnit.SECONDS));
        try {
            view(d, "muteonat").performClick();
            view(d, "selftitle").performClick();
            view(d, "muteonat").performClick();
            assertFalse(checked(d, "muteonat"));
            assertTrue(checked(d, "selftitle"));
            view(d, "完成").performClick();
            assertEquals("保存中…", text(d, "完成"));
        } finally { release.countDown(); }
        drain();
        assertFalse(d.isShowing());
        d = home(A);
        assertFalse(checked(d, "muteonat"));
        assertTrue(checked(d, "selftitle"));
        assertTrue(host.replies.isEmpty());

        // A failed write should restore the visible Switch and leave an actionable notice.
        Path config = ((java.io.File)call("getGroupConfigFile", A)).toPath();
        Files.writeString(config, "{");
        pick(d, "vote");
        assertFalse(checked(d, "vote"));
        assertTrue(device.notices.stream().anyMatch(item -> item.contains("未能保存")));
        assertTrue(host.errors.stream().anyMatch(item -> item.contains("保存群设置失败")));
    }

    @Test public void memberActionsAndStaleCallbacks() throws Exception {
        Dialog h = home(A); pick(h, "/on");
        device.checkLookupThread = true;
        Dialog m = member(A, TARGET);
        assertFalse(h.isShowing());
        assertTrue(text(m, "title").contains(TARGET));
        pick(m, "kick");
        assertTrue(text(m, "message").contains(TARGET) && text(m, "group").contains(A));
        View stale = view(m, "/kick " + TARGET);
        pick(m, "member"); stale.performClick(); drain(); effects();
        pick(m, "kick");
        host.roles.put(A + "/" + TARGET, "ADMIN");
        pick(m, "/kick " + TARGET);
        assertTrue(text(m, "message").contains("管理员"));
        assertFalse(banned(A, TARGET)); effects();
        host.roles.remove(A + "/" + TARGET);
        pick(m, "member"); pick(m, "duration"); pick(m, "/mute " + TARGET + " 10m");
        effects("mute " + A + " " + TARGET + " 600");
        pick(m, "member"); pick(m, "/unmute " + TARGET);
        effects("mute " + A + " " + TARGET + " 0");
        pick(m, "member"); pick(m, "ban"); pick(m, "/ban " + TARGET);
        effects("kick " + A + " " + TARGET + " true");
        assertTrue(banned(A, TARGET));
        assertFalse(text(m, "message").contains("[atUin="));
        assertTrue(host.replies.isEmpty());

        m = member(A, OTHER); pick(m, "kick");
        command("/off");
        pick(m, "/kick " + OTHER); effects();
        assertTrue(text(m, "message").contains("停用"));
        pick(m, "member"); pick(m, "/on");
        assertTrue(text(m, "title").contains(OTHER));
        pick(m, "kick"); stale = view(m, "/kick " + OTHER);
        call("chatInterface", 2, B, "另一群");
        stale.performClick(); drain(); effects();
        assertFalse(m.isShowing());
        m = member(A, OTHER); pick(m, "kick");
        device.foreground = null;
        view(m, "/kick " + OTHER).performClick(); drain(); effects();
        device.foreground = activity;
        Dialog other = home(B);
        assertEquals("已停用", text(other, "status"));
        stale = view(other, "/on");
        call("unLoadPlugin");
        stale.performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(other.isShowing());
        assertFalse((boolean)call("isSessionEnabled", B));
        assertTrue(host.errors.toString(), host.errors.isEmpty());
    }

    @Test public void enablingAutoUnmuteFromMenuProtectsTheOpenChat() throws Exception {
        call("chatInterface", 2, A, "测试群");
        Dialog d = home(A);
        pick(d, "/on");
        command("/admin add " + DELEGATE);
        call("setGlobalConfig", "delegate_mute_scan_interval", "10");
        pick(d, "unmutedelegate");
        assertTrue(checked(d, "unmutedelegate"));
        view(d, "完成").performClick();
        drain();
        assertFalse(d.isShowing());

        CountDownLatch released = new CountDownLatch(1);
        host.onUnmute = (group, user) -> {
            if (A.equals(group) && DELEGATE.equals(user)) {
                host.mutes.remove(group);
                released.countDown();
            }
        };
        host.mutes.put(A, List.of(new Muted(DELEGATE, 120)));
        assertTrue("mute appeared without a callback, chat remained open", released.await(15, TimeUnit.SECONDS));
        effects("mute " + A + " " + DELEGATE + " 0");
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h340dp-night-mdpi")
    public void nightPanelScrollsOnShortDisplays() throws Exception {
        Dialog d = home(A); pick(d, "/on");
        ScrollView panel = (ScrollView)view(d, "panel");
        int night = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        assertEquals(Configuration.UI_MODE_NIGHT_YES, night);
        assertEquals(Color.parseColor("#171F28"), ((GradientDrawable)panel.getBackground()).getColor().getDefaultColor());
        assertEquals(Color.parseColor("#EFF5FA"), ((Switch)view(d, "vote")).getCurrentTextColor());
        int w = d.getWindow().getAttributes().width, h = d.getWindow().getAttributes().height;
        assertTrue(w > 0 && w <= 320 && h > 0 && h < 340);
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, w, h);
        assertTrue(panel.canScrollVertically(1));
        panel.fullScroll(View.FOCUS_DOWN);
        assertTrue(panel.getScrollY() > 0);
        assertTrue(view(d, "完成").getHeight() >= 48);
    }
}
