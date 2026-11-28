import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/*
 * With the classpath from QFunRegression.java, run from the repository root:
 *   javac -encoding UTF-8 -cp "$CLASSPATH" -d "$classes" tests/QFun*Regression.java
 *   java --add-opens java.base/java.util=ALL-UNNAMED -cp "$classes:$CLASSPATH" QFunMenuRegression
 * QFun's registered callbacks run through BeanShell. The dialog double follows
 * Android's single-choice, multi-choice and button dismissal behavior.
 */
public class QFunMenuRegression extends QFunRegression {
    public interface DialogInterface {
        void dismiss();
        interface OnClickListener { void onClick(DialogInterface dialog, int index); }
        interface OnMultiChoiceClickListener { void onClick(DialogInterface dialog, int index, boolean checked); }
        interface OnDismissListener { void onDismiss(DialogInterface dialog); }
    }
    public static class Activity {
        volatile Thread uiThread;
        final ExecutorService ui = Executors.newSingleThreadExecutor(r -> uiThread = new Thread(r, "test-UI"));
        final BlockingQueue<AlertDialog> shown = new LinkedBlockingQueue<>();
        public boolean isFinishing() { return false; }
        public boolean isDestroyed() { return false; }
        public void runOnUiThread(Runnable action) {
            if (Thread.currentThread() == uiThread) action.run(); else ui.execute(action);
        }
        void requireUi() {
            if (Thread.currentThread() != uiThread) throw new AssertionError("view accessed off the UI thread");
        }
        void click(Runnable action) throws Exception { ui.submit(action).get(5, TimeUnit.SECONDS); }
    }
    public static class AlertDialog implements DialogInterface {
        final Activity activity;
        String title, message;
        List<CharSequence> labels;
        boolean[] checked;
        boolean closed;
        final Map<CharSequence,OnClickListener> buttons = new HashMap<>();
        OnClickListener choice;
        OnMultiChoiceClickListener toggle;
        OnDismissListener dismissed;
        AlertDialog(Activity activity) { this.activity = activity; activity.requireUi(); }
        public static class Builder {
            final AlertDialog dialog;
            public Builder(Activity activity) { dialog = new AlertDialog(activity); }
            public Builder setTitle(CharSequence value) { dialog.title = value.toString(); return this; }
            public Builder setMessage(CharSequence value) { dialog.message = value.toString(); return this; }
            public Builder setItems(CharSequence[] values, OnClickListener listener) {
                dialog.labels = Arrays.asList(values); dialog.choice = listener; return this;
            }
            public Builder setMultiChoiceItems(CharSequence[] values, boolean[] checked, OnMultiChoiceClickListener listener) {
                dialog.labels = Arrays.asList(values); dialog.checked = checked.clone(); dialog.toggle = listener; return this;
            }
            public Builder setPositiveButton(CharSequence name, OnClickListener l) { dialog.buttons.put(name, l); return this; }
            public Builder setNegativeButton(CharSequence name, OnClickListener l) { dialog.buttons.put(name, l); return this; }
            public Builder setNeutralButton(CharSequence name, OnClickListener l) { dialog.buttons.put(name, l); return this; }
            public AlertDialog create() { return dialog; }
        }
        public void setOnDismissListener(OnDismissListener listener) { dismissed = listener; }
        public void show() { activity.requireUi(); activity.shown.add(this); }
        public void dismiss() {
            activity.requireUi();
            if (!closed) { closed = true; if (dismissed != null) dismissed.onDismiss(this); }
        }
        void press(String label) throws Exception {
            activity.click(() -> {
                if (closed) throw new AssertionError("click after dismiss");
                if (buttons.containsKey(label)) {
                    OnClickListener listener = buttons.get(label);
                    if (listener != null) listener.onClick(this, -1);
                    dismiss();
                } else {
                    int i = labels.indexOf(label);
                    if (i < 0) throw new AssertionError("unknown row " + label);
                    if (checked != null) { checked[i] = !checked[i]; toggle.onClick(this, i, checked[i]); }
                    else { choice.onClick(this, i); dismiss(); }
                }
            });
        }
    }

    public static class MenuHost extends Host {
        final Activity activity = new Activity();
        volatile Activity foreground = activity;
        final List<String> notices = new CopyOnWriteArrayList<>();
        public Activity getNowActivity() { return foreground; }
        public void toast(Object value) { notices.add(value.toString()); }
        public Object getMemberInfo(String group, String uin) {
            if (Thread.currentThread() == activity.uiThread) throw new AssertionError("QQ lookup on UI thread");
            return super.getMemberInfo(group, uin);
        }
    }
    final MenuHost device = new MenuHost();
    void start() throws Exception {
        host = device;
        super.start();
        interpreter.eval("import QFunMenuRegression.AlertDialog; import QFunMenuRegression.DialogInterface;");
    }
    AlertDialog shown() throws Exception {
        AlertDialog d = device.activity.shown.poll(5, TimeUnit.SECONDS);
        if (d == null) throw new AssertionError("no dialog, errors=" + host.errors + ", toasts=" + device.notices);
        return d;
    }
    AlertDialog pick(AlertDialog dialog, String row) throws Exception { dialog.press(row); return shown(); }
    AlertDialog home(String group) throws Exception {
        call(host.floatingMenus.get("群管菜单"), 2, group, "测试群");
        return shown();
    }
    AlertDialog member(String group, String user) throws Exception {
        Msg msg = new Msg(); msg.peerUin = group; msg.userUin = user;
        call(host.messageMenus.get("管理此成员"), msg);
        return shown();
    }

    void checkMenu() throws Exception {
        // The JVM interpreter accepts primitive-array fields that fail during instance initialization on QFun.
        Class<?> pageType = (Class<?>)interpreter.eval("MenuPage.class");
        check(Arrays.stream(pageType.getDeclaredFields()).map(field -> field.getType())
                .noneMatch(type -> type.isArray() && type.getComponentType().isPrimitive()),
                "menu page must initialize on QFun without a scripted primitive-array field");
        check(host.floatingMenus.containsKey("群管菜单") && host.messageMenus.containsKey("管理此成员"), "registered QFun menus");
        check(host.messageMenuTypes.get("管理此成员").length == 0, "long-press menu registered for all message types");
        call(host.floatingMenus.get("群管菜单"), 1, A, "私聊");
        check(device.notices.get(0).contains("群聊"), "private chat rejected");
        Msg invalid = new Msg(); invalid.peerUin = A; invalid.userUin = "0";
        call(host.messageMenus.get("管理此成员"), invalid);
        check(device.notices.get(1).contains("发送者"), "message without an individual sender rejected");
        device.foreground = null;
        call(host.floatingMenus.get("群管菜单"), 2, A, "测试群");
        check(device.notices.get(2).contains("重新打开"), "missing foreground activity handled");
        device.foreground = device.activity;
        post(A, MEMBER, "/menu");
        check(device.activity.shown.isEmpty() && host.replies.isEmpty(), "incoming messages cannot open native UI");

        AlertDialog d = home(A);
        check(d.title.contains(A) && d.title.contains("测试群") && d.message.contains("停用"), "current group shown before enabling");
        check(d.labels == null && d.checked == null, "disabled page has no list or checkboxes");
        d = pick(d, "启用群管");
        check(d.labels.equals(List.of("艾特禁言", "禁言期间退群拉黑", "自助头衔", "自动解禁代管", "投票功能"))
                && Arrays.equals(d.checked, new boolean[5]), "five unchecked switches keep their display order");
        d = pick(d, "禁言期间退群拉黑");
        check(d.checked[d.labels.indexOf("禁言期间退群拉黑")] && !(boolean)call("isEnabled", B, "autoban"), "switch updates only current group");
        d = pick(d, "投票功能");
        check(Arrays.equals(d.checked, new boolean[]{false, true, false, false, true}), "enabled flags match their own rows");
        post(A, MEMBER, "/vote kick " + TARGET);
        int chatReplies = host.replies.size();
        d = pick(d, "投票功能");
        check(!hasVote(A) && !d.checked[d.labels.indexOf("投票功能")], "menu switch also cancels active vote");

        host.mutes.put(A, List.of(new Muted(OTHER, 55)));
        AlertDialog lists = pick(d, "名单与投票");
        check(lists.checked == null && lists.labels.equals(List.of("禁言名单", "本群黑名单", "全局代管名单", "当前投票")),
                "list navigation uses ordinary single-choice rows");
        d = pick(lists, "禁言名单");
        check(d.message.contains(OTHER), "live QQ mute list shown locally");
        lists = pick(d, "返回");
        host.muteListUnavailable = true;
        d = pick(lists, "禁言名单");
        check(d.message.contains("暂时无法读取"), "unavailable list distinguished from empty");
        host.muteListUnavailable = false;
        lists = pick(d, "返回");
        d = pick(lists, "本群黑名单");
        check(d.message.contains("为空"), "empty blacklist shown");
        lists = pick(d, "返回");
        d = pick(lists, "当前投票");
        check(d.message.contains("投票已关闭"), "vote status shares group gate");
        lists = pick(d, "返回");
        d = pick(lists, "返回");
        d.press("完成");
        check(host.replies.size() == chatReplies, "reading or changing settings sends no chat messages");
        d = home(A);
        check(d.checked[d.labels.indexOf("禁言期间退群拉黑")], "reopening reads persisted values");
        d = pick(pick(d, "停用群管"), "返回");
        check((boolean)call("isSessionEnabled", A), "return from confirmation keeps group active");
        d = pick(pick(d, "停用群管"), "停用");
        check(d.message.contains("停用") && !(boolean)call("isSessionEnabled", A), "confirmed menu action disables group");
        d = pick(d, "启用群管");

        AlertDialog m = member(A, TARGET);
        check(d.closed && m.title.contains(TARGET) && m.title.contains(A), "member in the selected message, previous dialog closed");
        AlertDialog confirm = pick(m, "踢出本群…");
        check(confirm.message.contains(TARGET) && confirm.message.contains(A), "confirm identifies group and target");
        m = pick(confirm, "返回");
        effects();
        confirm = pick(m, "踢出本群…");
        host.roles.put(A + "/" + TARGET, "ADMIN");
        AlertDialog result = pick(confirm, "踢出");
        check(result.message.contains("管理员") && !banned(A, TARGET), "live native role still protects member");
        effects();
        host.roles.remove(A + "/" + TARGET);
        m = pick(result, "返回");
        result = pick(pick(m, "禁言…"), "10 分钟");
        effects("mute " + A + " " + TARGET + " 600");
        m = pick(result, "返回");
        result = pick(m, "解除禁言");
        effects("mute " + A + " " + TARGET + " 0");
        m = pick(result, "返回");
        result = pick(pick(m, "踢出并拉黑…"), "踢出并拉黑");
        effects("kick " + A + " " + TARGET + " true");
        check(banned(A, TARGET) && !result.message.contains("[atUin=") && host.replies.size() == chatReplies,
                "member action persists ban and shows readable local feedback");

        confirm = pick(member(A, OTHER), "踢出本群…");
        command("/off");
        result = pick(confirm, "踢出");
        effects();
        check(result.message.contains("停用"), "disabled group blocks a previously opened action");
        d = pick(pick(result, "返回"), "启用群管");
        check(d.labels.contains("禁言…"), "enabling from member shortcut returns to selected member");
        confirm = pick(d, "踢出本群…");
        call("chatInterface", 2, B, "另一群");
        final AlertDialog stale = confirm;
        device.activity.click(() -> stale.buttons.get("踢出").onClick(stale, -1));
        check(stale.closed, "switching groups dismisses old dialog");
        effects();
        confirm = pick(member(A, OTHER), "踢出本群…");
        device.foreground = null;
        confirm.press("踢出");
        ((ExecutorService)interpreter.get("menuWorker")).submit(() -> {}).get(5, TimeUnit.SECONDS);
        effects();
        device.foreground = device.activity;
        d = home(B);
        check(d.message.contains("停用"), "second group independent");
        call("unLoadPlugin");
        final AlertDialog unloaded = d;
        device.activity.click(() -> unloaded.buttons.get("启用群管").onClick(unloaded, -1));
        check(unloaded.closed && !(boolean)call("isSessionEnabled", B), "unload invalidates old callbacks");
        check(host.errors.isEmpty(), "no unexpected host errors");
    }
    public static void main(String[] args) throws Exception {
        QFunMenuRegression tests = new QFunMenuRegression();
        tests.source = args.length == 0 ? "plugin/main.java" : args[0];
        tests.dataDirectory = Files.createTempDirectory("qfun-menu-");
        try {
            tests.start();
            tests.checkMenu();
            System.out.println(tests.checks + " QFun menu checks passed");
        } finally {
            if (tests.script != null) tests.call("unLoadPlugin");
            tests.device.activity.ui.shutdown();
            try (java.util.stream.Stream<Path> paths = Files.walk(tests.dataDirectory)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.deleteIfExists(p);
            }
        }
    }
}
