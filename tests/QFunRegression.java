import bsh.Interpreter;
import bsh.This;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

/*
 * Run from the repository root with a JDK 11+ and these test-only JARs on CLASSPATH.
 *   org.apache-extras.beanshell:bsh:2.0b6
 *   com.vaadin.external.google:android-json:0.0.20131108.vaadin1
 *   java --add-opens java.base/java.util=ALL-UNNAMED tests/QFunRegression.java
 * The interpreter loads plugin/main.java directly. QQ operations are recorded by Host.
 */
public class QFunRegression {
    static final String OWNER = "900001", DELEGATE = "900002", MEMBER = "900003";
    static final String A = "800001", B = "800002";
    static final String TARGET = "910001", REPORTER = "910002", OTHER = "910003";

    public static class Msg {
        public int type = 2;
        public long msgId = 42;
        public String msg, peerUin, userUin;
        public List<String> atList;
        public Map<String,String> atMap;
    }
    public static class Muted {
        public String user, userName;
        public long time;
        Muted(String user, long seconds) { this.user = user; this.time = seconds; }
    }
    public static class Member {
        public String role, uinName;
        Member(String role) { this.role = role; }
    }
    public static class Host {
        public List<String> calls = new CopyOnWriteArrayList<>();
        public List<String> replies = new CopyOnWriteArrayList<>();
        public List<String> errors = new CopyOnWriteArrayList<>();
        public Map<String,String> floatingMenus = new HashMap<>(), messageMenus = new HashMap<>();
        public Map<String,int[]> messageMenuTypes = new HashMap<>();
        public void addItem(String name, String callback) { floatingMenus.put(name, callback); }
        public void addMenuItem(String name, String callback, int[] types) {
            messageMenuTypes.put(name, Arrays.copyOf(types, types.length));
            messageMenus.put(name, callback);
        }
        public Map<String,List<Muted>> mutes = new ConcurrentHashMap<>();
        public List<String> muteListReads = new CopyOnWriteArrayList<>();
        public volatile boolean muteListUnavailable;
        public Map<String,String> roles = Collections.synchronizedMap(new HashMap<>());
        public Set<String> failingRoleLookups = ConcurrentHashMap.newKeySet();
        public volatile BiConsumer<String,String> onUnmute;
        public Object getMemberInfo(String group, String uin) {
            String key = group + "/" + uin;
            if (failingRoleLookups.contains(key)) throw new IllegalStateException("role lookup failed");
            String role = roles.getOrDefault(key, OWNER.equals(uin) ? "ADMIN" : "MEMBER");
            return role == null ? null : new Member(role);
        }
        public List<?> getAllFriend() { return new LinkedList<>(); }
        public List<Muted> getProhibitList(String group) {
            muteListReads.add(group);
            if (muteListUnavailable) return null;
            return new LinkedList<>(mutes.getOrDefault(group, Collections.emptyList()));
        }
        public void shutUp(String group, String target, long seconds) {
            calls.add("mute " + group + " " + target + " " + seconds);
            BiConsumer<String,String> action = onUnmute;
            if (seconds == 0 && action != null) action.accept(group, target);
        }
        public void shutUpAll(String group, boolean on) { calls.add("all " + group + " " + on); }
        public void kickGroup(String group, String target, boolean ban) { calls.add("kick " + group + " " + target + " " + ban); }
        public void setGroupMemberTitle(String group, String target, String title) { calls.add("title " + target); }
        public void sendReplyMsg(String group, long id, String content, int type) { replies.add(group + " " + content); }
        public void sendMsg(String group, String content, int type) { replies.add(group + " " + content); }
        public boolean rejectPictures;
        public void sendPic(String group, String path, int type) {
            calls.add("pic " + group + " " + type + " " + path);
            if (rejectPictures) throw new IllegalStateException("picture rejected");
        }
        public void log(String error) { errors.add(error); }
    }
    Path dataDirectory;
    String source;
    Interpreter interpreter;
    This script;
    Host host = new Host();
    int checks;

    void start() throws Exception {
        interpreter = new Interpreter();
        interpreter.set("pluginPath", dataDirectory.toString());
        interpreter.set("myUin", OWNER);
        interpreter.getNameSpace().importObject(host);
        interpreter.source(source);
        script = (This) interpreter.eval("this");
    }
    Object call(String name, Object... args) throws Exception { return bsh.Primitive.unwrap(script.invokeMethod(name, args)); }
    void message(String group, String sender, String text, List<String> mentions, Map<String,String> labels) throws Exception {
        Msg m = new Msg();
        m.peerUin = group; m.userUin = sender; m.msg = text; m.atList = mentions; m.atMap = labels;
        call("onMsg", m);
    }
    void post(String group, String sender, String text) throws Exception { message(group, sender, text, null, null); }
    void command(String text) throws Exception { post(A, OWNER, text); }
    String last() { return host.replies.get(host.replies.size() - 1); }
    void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name + "\ncalls=" + host.calls + "\nlast=" + (host.replies.isEmpty() ? "empty" : last()) + "\nerrors=" + host.errors);
        checks++;
    }
    void effects(String... expected) {
        check(host.calls.equals(Arrays.asList(expected)), "expected effects " + Arrays.toString(expected));
        host.calls.clear();
    }
    boolean banned(String group, String user) throws Exception {
        Path path = dataDirectory.resolve("config/banlist/" + group + ".txt");
        return Files.exists(path) && Files.readAllLines(path).contains(user);
    }
    TimerTask timer(String group) throws Exception {
        return (TimerTask) interpreter.eval("getGroupState(\"" + group + "\").vote.timeoutTask");
    }

    void checkCommands() throws Exception {
        command("/on");
        command("/set mutetime 5");
        check("5".equals(call("getGlobalConfig", "default_mute_time", "")), "single digit mutetime stored");
        command("/set mutetime 86400");
        check("86400".equals(call("getGlobalConfig", "default_mute_time", "")), "README mutetime stored");
        for (String bad : Arrays.asList("0", "2592001", "86400 extra", "1.5", "abc")) {
            command("/set mutetime " + bad);
            check("86400".equals(call("getGlobalConfig", "default_mute_time", "")), "invalid setting preserved value");
        }
        command("/mute all");
        command("/unmute all");
        effects("all " + A + " true", "all " + A + " false");

        message(A, OWNER, "/kick " + TARGET + " 广告由 @值班员 举报", List.of(REPORTER), Map.of(REPORTER, "@值班员"));
        effects("kick " + A + " " + TARGET + " false");
        check(last().contains("理由: 广告由 @值班员 举报"), "plain and mentioned reason preserved");
        message(A, OWNER, "/kick @小 明\u2005" + OTHER + " 重复发言 @值班员", List.of(TARGET, REPORTER), Map.of(TARGET, "小 明\u2005", REPORTER, "@值班员"));
        effects("kick " + A + " " + TARGET + " false", "kick " + A + " " + OTHER + " false");
        message(A, OWNER, "/mute [atUin=" + TARGET + "] 1h @值班员 核对", List.of(TARGET, REPORTER), Map.of(REPORTER, "值班员"));
        effects("mute " + A + " " + TARGET + " 3600");
        check(last().contains("理由: @值班员 核对"), "reason starts with a mention after time");
        message(A, OWNER, "/kick @甲 @乙 广告", List.of(TARGET, OTHER), null);
        effects("kick " + A + " " + TARGET + " false", "kick " + A + " " + OTHER + " false");
        message(A, OWNER, "/kick @手写 原因 @值班员", List.of(REPORTER), null);
        effects();
        message(A, OWNER, "/kick @值班员 消息末尾才有真艾特@值班员", List.of(REPORTER), Map.of(REPORTER, "值班员"));
        effects();
        message(A, OWNER, "/kick @同名 广告由 @同名 举报", List.of(TARGET, REPORTER), Map.of(TARGET, "同名", REPORTER, "同名"));
        effects("kick " + A + " " + TARGET + " false");
        message(A, OWNER, "/kick " + TARGET + " -- @值班员 举报", List.of(REPORTER), Map.of(REPORTER, "值班员"));
        effects("kick " + A + " " + TARGET + " false");
        check(last().contains("理由: @值班员 举报"), "explicit beginning of reason");
        message(A, OWNER, "/mute [atUin=" + TARGET + "][atUin=" + OTHER + "]30s 复核", List.of(TARGET, OTHER), null);
        effects("mute " + A + " " + TARGET + " 30", "mute " + A + " " + OTHER + " 30");
        command("/mute " + TARGET + " 49711d");
        effects();
        message(A, OWNER, "/fban " + TARGET + " 不当内容 @值班员", List.of(REPORTER), Map.of(REPORTER, "值班员"));
        effects("kick " + A + " " + TARGET + " true");
        check(Files.readAllLines(dataDirectory.resolve("config/fban_list.txt")).equals(List.of(TARGET + "|不当内容 @值班员")), "only target saved with full reason");
        command("/unfban " + TARGET);
        command("/admin add " + DELEGATE);
        command("/toggle muteonat on");
        command("/set mutetime 5");
        for (String sender : List.of(MEMBER, DELEGATE, OWNER)) {
            message(A, sender, "@机器人", List.of(OWNER), Map.of(OWNER, "机器人"));
        }
        effects("mute " + A + " " + MEMBER + " 5");
    }

    void checkHelpImage() throws Exception {
        String group = "800013";
        int replies = host.replies.size();
        post(group, MEMBER, "/help");
        effects();
        check(host.replies.size() == replies, "help stays silent in a disabled group");

        post(group, OWNER, "/on");
        post(group, MEMBER, "/help");
        effects();
        check(last().contains("重新解压完整插件包") && host.errors.size() == 1 && host.errors.get(0).contains("help.png"),
                "incomplete installation reports a missing guide");
        host.errors.clear();
        Path installed = Files.copy(Path.of(source).resolveSibling("help.png"), dataDirectory.resolve("help.png"));
        String picture = "pic " + group + " 2 " + installed.toAbsolutePath();
        replies = host.replies.size();
        for (String sender : List.of(OWNER, DELEGATE, MEMBER)) {
            post(group, sender, "/help");
            effects(picture);
        }
        check(host.replies.size() == replies, "successful help sends only the installed image");

        host.rejectPictures = true;
        post(group, MEMBER, "/help");
        effects(picture);
        check(host.replies.size() == replies + 1 && last().contains("发送失败")
                && host.errors.size() == 1 && host.errors.get(0).contains(group), "picture rejection gives brief feedback");
        host.errors.clear();
        host.rejectPictures = false;
        post(group, OWNER, "/off");
    }

    void checkMuteEvents() throws Exception {
        command("/toggle unmutedelegate on");
        host.mutes.put(A, List.of(new Muted("911001", 45)));
        command("/toggle autoban on");
        host.mutes.remove(A); // QQ may already have dropped the member by the leave callback
        call("quitGroup", A, "911001");
        check(banned(A, "911001"), "already muted before feature enabled");
        call("quitGroup", A, "911002");
        check(!banned(A, "911002"), "ordinary departure");
        call("shutUpGroup", A, "911003", 60L, OWNER);
        call("quitGroup", A, "911003");
        call("quitGroup", A, "911003");
        check(Collections.frequency(Files.readAllLines(dataDirectory.resolve("config/banlist/" + A + ".txt")), "911003") == 1, "muted departure and duplicate callback");
        call("shutUpGroup", A, "911004", 60L, OWNER);
        call("shutUpGroup", A, "911004", 0L, OWNER);
        call("quitGroup", A, "911004");
        check(!banned(A, "911004"), "unmuted departure");
        host.mutes.put(A, List.of(new Muted("911010", 30), new Muted("911011", 30)));
        call("quitGroup", A, "911010");
        check(banned(A, "911010"), "live QQ list when an event is missing");
        call("shutUpGroup", A, "911011", 0L, OWNER);
        call("quitGroup", A, "911011");
        call("quitGroup", A, "911011");
        check(!banned(A, "911011"), "confirmed unmute overrides an older QQ list");
        call("joinGroup", A, "911011");
        call("quitGroup", A, "911011");
        check(banned(A, "911011"), "new membership uses its current mute status");
        host.mutes.remove(A);
        call("shutUpGroup", A, "911005", 1L, OWNER);
        Thread.sleep(1100);
        call("quitGroup", A, "911005");
        check(!banned(A, "911005"), "expired mute");
        call("shutUpGroup", A, "0", 60L, OWNER);
        call("quitGroup", A, "911006");
        check(!banned(A, "911006"), "whole group mute does not mark individuals");
        call("shutUpGroup", A, DELEGATE, 45L, OWNER);
        effects("mute " + A + " " + DELEGATE + " 0");
        call("shutUpGroup", A, DELEGATE, 0L, OWNER);
        call("quitGroup", A, DELEGATE);
        check(!banned(A, DELEGATE), "protected member departure");
        call("joinGroup", A, "911003");
        effects("kick " + A + " 911003 true");

        call("shutUpGroup", A, "911007", 45L, OWNER);
        command("/off");
        call("quitGroup", A, "911007");
        call("joinGroup", A, "911003");
        call("shutUpGroup", A, DELEGATE, 45L, OWNER);
        effects();
        check(!banned(A, "911007"), "off suppresses departure blacklist");
        command("/off");
        check(last().contains("无需重复禁用"), "repeat off");
        command("/on");
        call("quitGroup", A, "911007");
        check(!banned(A, "911007"), "off clears old mute state");

        call("shutUpGroup", A, "911008", 60L, OWNER);
        command("/toggle autoban off");
        call("quitGroup", A, "911008");
        command("/toggle autoban on");
        call("quitGroup", A, "911008");
        check(!banned(A, "911008"), "toggle reset");
        call("unLoadPlugin");
        host.mutes.put(A, List.of(new Muted("911009", 45)));
        start();
        host.mutes.remove(A);
        call("quitGroup", A, "911009");
        check(banned(A, "911009"), "active mute restored on reload from QQ");
        check(banned(A, "911003"), "existing blacklist survives reload");
    }

    TimerTask unmuteCheck(String groupId) throws Exception {
        Object group = call("getGroupState", groupId);
        synchronized (group) {
            String pending = "getGroupState(\"" + groupId + "\").pendingUnmutes.get(\"" + DELEGATE + "\")";
            return (TimerTask) interpreter.eval(pending + " == null ? null : " + pending + ".check");
        }
    }
    TimerTask unmuteCheck() throws Exception { return unmuteCheck(A); }

    void advanceUnmuteCheck(String groupId) throws Exception {
        TimerTask check = unmuteCheck(groupId);
        if (check == null) throw new AssertionError("no pending delegate unmute check");
        check.cancel();
        check.run();
    }
    void advanceUnmuteCheck() throws Exception { advanceUnmuteCheck(A); }

    void checkDelegateUnmute() throws Exception {
        String unmute = "mute " + A + " " + DELEGATE + " 0";
        List<Muted> bothMuted = List.of(new Muted(DELEGATE, 300), new Muted(MEMBER, 300));
        command("/toggle unmutedelegate on");

        // The host silently ignores the first request. Use the real scheduled check to recover.
        host.mutes.put(A, bothMuted);
        CountDownLatch released = new CountDownLatch(1);
        AtomicInteger attempts = new AtomicInteger();
        host.onUnmute = (group, user) -> {
            if (attempts.incrementAndGet() == 2) {
                host.mutes.put(group, List.of(new Muted(MEMBER, 300)));
                released.countDown();
            }
        };
        call("shutUpGroup", A, DELEGATE, 300L, OWNER);
        call("shutUpGroup", A, DELEGATE, 300L, OWNER);
        check(released.await(5, TimeUnit.SECONDS), "silent unmute failure recovered");
        check(host.mutes.get(A).stream().noneMatch(m -> DELEGATE.equals(m.user)), "delegate actually unmuted");
        effects(unmute, unmute);
        advanceUnmuteCheck();
        advanceUnmuteCheck();
        check(unmuteCheck() == null, "confirmed from live list without an unmute event");
        host.onUnmute = null;

        // A mute event can arrive before the host's list includes that member.
        call("shutUpGroup", A, DELEGATE, 90L, OWNER);
        advanceUnmuteCheck();
        check(unmuteCheck() != null, "one early empty result is inconclusive");
        host.mutes.put(A, bothMuted);
        advanceUnmuteCheck();
        effects(unmute, unmute);
        TimerTask previousMute = unmuteCheck();
        call("shutUpGroup", A, DELEGATE, 0L, OWNER);
        call("shutUpGroup", A, DELEGATE, 90L, OWNER);
        previousMute.run();
        effects(unmute);
        command("/admin rm " + DELEGATE);
        advanceUnmuteCheck();
        check(unmuteCheck() == null, "removed delegate is no longer retried");
        effects();
        command("/admin add " + DELEGATE);

        // On a permanently denied request, stop after the budget and report the observed state.
        host.roles.put(A + "/" + OWNER, "MEMBER");
        host.onUnmute = (group, user) -> { throw new IllegalStateException("simulated refusal"); };
        host.muteListUnavailable = true;
        call("shutUpGroup", A, DELEGATE, 300L, OWNER);
        advanceUnmuteCheck();
        host.muteListUnavailable = false;
        advanceUnmuteCheck();
        advanceUnmuteCheck();
        effects(unmute, unmute, unmute);
        check(unmuteCheck() == null, "permanent failure terminates");
        check(host.errors.size() == 1 && host.errors.get(0).contains(A) && host.errors.get(0).contains(DELEGATE)
                && host.errors.get(0).contains("QQ 仍列为禁言") && host.errors.get(0).contains("MEMBER")
                && host.errors.get(0).contains("simulated refusal"), "single diagnostic for confirmed failure");
        host.errors.clear();
        host.roles.remove(A + "/" + OWNER);
        host.onUnmute = null;

        host.muteListUnavailable = true;
        call("shutUpGroup", A, DELEGATE, 300L, OWNER);
        for (int check = 0; check < 3; check++) advanceUnmuteCheck();
        effects(unmute, unmute, unmute);
        check(host.errors.size() == 1 && host.errors.get(0).contains("无法读取禁言名单"),
                "unavailable list never reported as confirmed");
        host.errors.clear();
        host.muteListUnavailable = false;

        command("/toggle unmutedelegate off");
        command("/toggle unmutedelegate on");
        effects(unmute);
        TimerTask beforeOff = unmuteCheck();
        command("/off");
        beforeOff.run();
        effects();
        command("/on");
        effects(unmute);
        TimerTask beforeLeave = unmuteCheck();
        call("quitGroup", A, DELEGATE);
        beforeLeave.run();
        effects();

        call("unLoadPlugin");
        start();
        effects(unmute);
        TimerTask beforeDisable = unmuteCheck();
        command("/toggle unmutedelegate off");
        beforeDisable.run();
        effects();
        host.mutes.remove(A);
        command("/toggle unmutedelegate on");
        host.mutes.put(A, bothMuted);  // missed mute callback recovered on group chat entry
        call("chatInterface", 1, A, "private");
        effects();
        call("chatInterface", 2, A, "group");
        call("chatInterface", 2, A, "group");
        effects(unmute);
        TimerTask beforeUnload = unmuteCheck();
        call("unLoadPlugin");
        beforeUnload.run();
        effects();
        host.mutes.remove(A);
        start();

        // Some hosts can deliver the zero-duration acknowledgement inside shutUp().
        host.onUnmute = (group, user) -> {
            try { call("shutUpGroup", group, user, 0L, OWNER); }
            catch (Exception e) { throw new RuntimeException(e); }
        };
        call("shutUpGroup", A, DELEGATE, 90L, OWNER);
        effects(unmute);
        check(unmuteCheck() == null, "synchronous acknowledgement schedules no retry");
        host.onUnmute = null;
    }

    TimerTask delegateScan(String groupId) throws Exception {
        return (TimerTask) interpreter.eval("getGroupState(\"" + groupId + "\").delegateScan");
    }

    void checkOpenChatUnmute() throws Exception {
        String open = "800011", other = "800012";
        String release = "mute " + open + " " + DELEGATE + " 0";
        List<Muted> muted = List.of(new Muted(DELEGATE, 300), new Muted(MEMBER, 300), new Muted("0", 300));
        post(open, OWNER, "/on");
        post(other, OWNER, "/on");
        call("chatInterface", 2, open, "group");

        // Enter the chat once. Enabling the feature cannot read the list yet.
        Object interval = interpreter.get("delegateScanIntervalMs");
        interpreter.set("delegateScanIntervalMs", 80L);
        host.muteListUnavailable = true;
        post(open, OWNER, "/toggle unmutedelegate on");
        TimerTask first = delegateScan(open);
        check(first != null && delegateScan(other) == null, "only opted-in groups have a recurring scan");
        CountDownLatch released = new CountDownLatch(1);
        host.onUnmute = (group, user) -> {
            if (open.equals(group) && DELEGATE.equals(user)) {
                host.mutes.put(group, List.of(new Muted(MEMBER, 300)));
                released.countDown();
            }
        };
        host.mutes.put(open, muted);
        host.mutes.put(other, muted);
        host.muteListUnavailable = false;
        check(released.await(4, TimeUnit.SECONDS), "real timer finds a newly muted delegate in a silent, open chat without a callback or re-entry");
        effects(release);
        check(host.mutes.get(open).size() == 1 && MEMBER.equals(host.mutes.get(open).get(0).user)
                && host.mutes.get(other).equals(muted), "ordinary members and the other group's mutes stay intact");
        check(!host.muteListReads.contains(other), "no polling in the group without auto-unmute");
        host.onUnmute = null;

        interpreter.set("delegateScanIntervalMs", interval);
        post(open, OWNER, "/toggle unmutedelegate off");
        int reads = Collections.frequency(host.muteListReads, open);
        first.run();
        check(delegateScan(open) == null && Collections.frequency(host.muteListReads, open) == reads,
                "switching off invalidates even a queued scan");
        host.mutes.remove(open);
        post(open, OWNER, "/toggle unmutedelegate on");
        TimerTask watch = delegateScan(open);
        post(open, OWNER, "/toggle unmutedelegate on");
        call("chatInterface", 2, open, "group");
        check(watch != first && delegateScan(open) == watch, "re-enabling replaces the watcher once");
        host.mutes.put(open, muted);
        first.run(); effects();
        watch.run();
        TimerTask pending = unmuteCheck(open);
        watch.run();
        check(pending == unmuteCheck(open), "list discovery leaves pending verification intact");
        for (int i = 0; i < 3; i++) advanceUnmuteCheck(open);
        effects(release, release, release);
        watch.run(); watch.run(); effects();
        check(host.errors.size() == 1 && host.errors.get(0).contains("自动解禁未确认"),
                "persistent failure does not restart or relog on every scan");
        host.errors.clear();

        String cooldown = "getGroupState(\"" + open + "\").unmuteRetryAfter.put(\"" + DELEGATE + "\", 0L)";
        host.roles.put(open + "/" + OWNER, "MEMBER");
        interpreter.eval(cooldown); watch.run(); effects();
        host.roles.remove(open + "/" + OWNER);
        interpreter.eval(cooldown); watch.run(); effects(release);
        call("shutUpGroup", open, DELEGATE, 0L, OWNER);
        post(open, OWNER, "/off");
        reads = Collections.frequency(host.muteListReads, open);
        watch.run();
        check(delegateScan(open) == null && Collections.frequency(host.muteListReads, open) == reads,
                "disabling administration stops the scan");
        host.mutes.remove(open);
        post(open, OWNER, "/on");
        watch = delegateScan(open);
        check(watch != null, "enabling administration restores its saved watch");
        call("unLoadPlugin");
        host.mutes.put(open, muted);
        watch.run(); effects();
        host.mutes.remove(open);
        start();
        watch = delegateScan(open);
        check(watch != null, "reload arms the watcher before the next chat entry");
        host.mutes.put(open, muted); watch.run(); effects(release);
        post(open, OWNER, "/off");
        host.mutes.remove(open); host.mutes.remove(other);
        post(other, OWNER, "/off");
    }

    void checkGroupIsolation() throws Exception {
        String disabled = "800003";
        post(B, OWNER, "/on");
        post(B, OWNER, "/alliance add");
        post(disabled, OWNER, "/on");
        post(disabled, OWNER, "/alliance add");
        post(disabled, OWNER, "/off");
        command("/fban " + TARGET + " 联盟测试");
        long deadline = System.currentTimeMillis() + 3000;
        String call = "kick " + B + " " + TARGET + " true";
        while (!host.calls.contains(call) && System.currentTimeMillis() < deadline) Thread.sleep(20);
        Thread.sleep(370);
        effects("kick " + A + " " + TARGET + " true", call);
        call("joinGroup", disabled, TARGET);
        effects();
        command("/unfban " + TARGET);
        post(B, OWNER, "/toggle autoban on");
        call("shutUpGroup", A, "922222", 120L, OWNER);
        call("quitGroup", B, "922222");
        check(!banned(B, "922222"), "a mute in another group does not blacklist");
        call("quitGroup", A, "922222");
        check(banned(A, "922222"), "mute tracked separately per group");
    }

    boolean hasVote(String group) throws Exception {
        return (boolean) interpreter.eval("getGroupState(\"" + group + "\").vote != null");
    }

    void checkVoteToggle() throws Exception {
        String fresh = "800007";
        post(fresh, OWNER, "/on");
        post(fresh, OWNER, "/status");
        check(last().contains("投票功能: 关"), "new group defaults to voting off");
        command("/status");
        check(last().contains("投票功能: 关") && last().contains("禁言期间退群拉黑: 开"),
                "existing settings without a vote key default to voting off");
        post(A, MEMBER, "/toggle vote on");
        check(last().contains("权限不足"), "only host or delegate can enable voting");
        for (String request : List.of("/vote kick " + TARGET, "/vote status", "/vote cancel",
                "/vote set count 20", "/vote set timeout 300")) {
            command(request);
            check(last().contains("/toggle vote on") && !hasVote(A), "disabled command: " + request);
        }
        check("missing".equals(call("getGlobalConfig", "vote_count", "missing"))
                && "missing".equals(call("getGlobalConfig", "vote_timeout", "missing")), "disabled group cannot edit global settings");
        int replies = host.replies.size();
        post(A, MEMBER, "/yes");
        check(host.replies.size() == replies, "no reply to /yes with voting off");
        effects();

        post(A, DELEGATE, "/toggle vote on");
        command("/status");
        check(last().contains("投票功能: 开") && last().contains("禁言期间退群拉黑: 开"),
                "delegate enabled voting and preserved other settings");
        post(A, MEMBER, "/vote set count 20");
        check(last().contains("权限不足") && "missing".equals(call("getGlobalConfig", "vote_count", "missing")),
                "voting does not grant settings access");
        post(B, MEMBER, "/vote kick " + TARGET);
        check(!hasVote(B) && last().contains("/toggle vote on"), "enabling one group does not enable another");
        post(B, OWNER, "/toggle vote on");
        post(B, MEMBER, "/vote kick " + TARGET);
        TimerTask otherGroup = timer(B);
        post(A, MEMBER, "/vote kick " + TARGET);
        TimerTask old = timer(A);
        post(A, DELEGATE, "/toggle vote off");
        check(last().contains("当前投票已取消") && !hasVote(A) && !old.cancel(), "disabling cancels the scheduled task");
        replies = host.replies.size();
        old.run();
        post(A, DELEGATE, "/yes");
        check(host.replies.size() == replies && timer(B) == otherGroup, "disabled group and timer stay silent");
        effects();
        command("/toggle vote on");
        command("/vote kick " + OTHER);
        TimerTask replacement = timer(A);
        replies = host.replies.size();
        old.run();
        check(timer(A) == replacement && host.replies.size() == replies, "old timer cannot end a vote after re-enabling");
        post(B, OWNER, "/toggle vote off");
        check(!hasVote(B) && timer(A) == replacement, "other group can independently cancel its vote");
        command("/vote cancel");

        call("unLoadPlugin");
        start();
        command("/status");
        check(last().contains("投票功能: 开"), "enabled flag survives reload");
        post(B, OWNER, "/status");
        check(last().contains("投票功能: 关") && last().contains("禁言期间退群拉黑: 开"),
                "disabled flag and other group settings survive reload");

        Path broken = dataDirectory.resolve("config/group_config/" + fresh + ".json");
        Files.writeString(broken, "{");
        post(fresh, DELEGATE, "/toggle vote on");
        check(last().contains("未能保存") && "{".equals(Files.readString(broken)), "unreadable config preserved on toggle");
        check(host.errors.size() == 1 && host.errors.get(0).contains(fresh), "failed save identifies group in log");
        host.errors.clear();
        post(fresh, OWNER, "/off");
    }

    void checkRemovalRoles() throws Exception {
        String hostKey = A + "/" + OWNER, targetKey = A + "/" + TARGET;
        for (String hostRole : Arrays.asList("MEMBER", null, "UNKNOWN_ADMIN")) {
            host.roles.put(hostKey, hostRole);
            command("/kick " + TARGET);
            command("/ban " + TARGET);
            command("/fban " + TARGET);
            effects();
            check(!banned(A, TARGET) && !(boolean) call("isFbanUser", TARGET), "blocked host wrote no ban");
            post(A, DELEGATE, "/ban list");
            check(last().contains("本群黑名单"), "delegate can list bans independently of native role");
        }
        host.roles.put(hostKey, "OWNER");
        for (String targetRole : Arrays.asList("OWNER", "ADMIN", null, "FORMER_MEMBER")) {
            host.roles.put(targetKey, targetRole);
            command("/kick " + TARGET);
            command("/ban " + TARGET);
            command("/fban " + TARGET);
            effects();
            check(!banned(A, TARGET) && !(boolean) call("isFbanUser", TARGET), "protected or unknown target wrote no ban");
        }
        host.roles.put(targetKey, "ADMIN");
        post(A, DELEGATE, "/kick " + TARGET + " " + OTHER);
        effects("kick " + A + " " + OTHER + " false");
        host.roles.remove(targetKey);
        for (String key : List.of(hostKey, targetKey)) {
            host.failingRoleLookups.add(key);
            command("/ban " + TARGET);
            check(last().contains("无法确认"), "failed role lookup explained in reply");
            effects();
            host.failingRoleLookups.remove(key);
        }
        post(A, MEMBER, "/kick " + OTHER);
        effects();
        host.roles.remove(hostKey);

        command("/toggle vote on");
        command("/vote set count 2");
        host.roles.put(targetKey, "OWNER");
        command("/vote fban " + TARGET);
        check(!hasVote(A) && last().contains("群主"), "protected target blocks proposal");
        host.roles.remove(targetKey);
        host.roles.put(hostKey, "MEMBER");
        command("/vote kick " + TARGET);
        check(!hasVote(A) && last().contains("管理权限"), "unprivileged host blocks proposal");
        host.roles.remove(hostKey);
        for (String action : List.of("kick", "ban", "fban")) {
            post(A, MEMBER, "/vote " + action + " " + TARGET);
            check(hasVote(A), "valid removal proposal: " + action);
            if (action.equals("kick")) host.roles.put(hostKey, "MEMBER");
            else host.roles.put(targetKey, action.equals("ban") ? "ADMIN" : null);
            post(A, DELEGATE, "/yes");
            check(!hasVote(A) && last().contains("投票执行失败"), "rechecked roles when vote passed: " + action);
            effects();
            check(!banned(A, TARGET) && !(boolean) call("isFbanUser", TARGET), "failed vote wrote no ban");
            host.roles.remove(hostKey);
            host.roles.remove(targetKey);
        }

        String onJoin = "911003"; // blacklisted in checkMuteEvents
        host.roles.put(A + "/" + onJoin, "ADMIN");
        call("joinGroup", A, onJoin);
        effects();
        check(host.errors.size() == 1 && host.errors.get(0).contains(onJoin) && host.errors.get(0).contains("管理员"),
                "local blacklist enforces current QQ role on join");
        host.errors.clear();
        host.roles.remove(A + "/" + onJoin);

        String noHostRole = "800004", noTargetInfo = "800005", allowed = "800006";
        for (String group : List.of(noHostRole, noTargetInfo, allowed)) {
            post(group, OWNER, "/on");
            post(group, OWNER, "/alliance add");
        }
        host.roles.put(B + "/" + TARGET, "ADMIN");
        host.roles.put(noHostRole + "/" + OWNER, "MEMBER");
        host.roles.put(noTargetInfo + "/" + TARGET, null);
        command("/fban " + TARGET + " 联盟群身份测试");
        String lastKick = "kick " + allowed + " " + TARGET + " true";
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (!host.calls.contains(lastKick) && System.nanoTime() < deadline) Thread.sleep(20);
        effects("kick " + A + " " + TARGET + " true", lastKick);
        check((boolean) call("isFbanUser", TARGET), "allowed origin saved alliance ban");
        for (String group : List.of(B, noHostRole, noTargetInfo))
            check(host.errors.stream().anyMatch(line -> line.contains("群=" + group) && line.contains(TARGET)),
                    "skipped alliance destination: " + group);
        check(host.errors.size() == 3, "only blocked alliance destinations logged");
        host.errors.clear();
        call("joinGroup", B, TARGET);
        call("joinGroup", allowed, TARGET);
        effects(lastKick);
        check(host.errors.size() == 1 && host.errors.get(0).contains("群=" + B)
                && host.errors.get(0).contains("管理员"), "alliance ban enforces current QQ role on join");
        host.errors.clear();
        command("/unfban " + TARGET);
        host.roles.remove(B + "/" + TARGET);
        host.roles.remove(noHostRole + "/" + OWNER);
        host.roles.remove(noTargetInfo + "/" + TARGET);
    }

    void checkVotes() throws Exception {
        command("/toggle vote on");
        command("/vote set count 3");
        command("/vote set timeout 10");
        command("/vote mute " + TARGET + " 30s cancel");
        TimerTask old = timer(A);
        check(last().contains("理由: cancel"), "vote reason cannot cancel vote");
        command("/vote mute " + OTHER);
        check(timer(A) == old, "malformed vote preserves existing session");
        command("/vote kick " + OTHER);
        check(timer(A) == old, "other proposal preserves active vote");
        command("/vote cancel");
        command("/vote set timeout 60");
        command("/vote mute " + OTHER + " 15s");
        TimerTask replacement = timer(A);
        old.run();
        check(timer(A) == replacement, "late callback did not cancel replacement");
        command("/vote set count 2");
        post(A, MEMBER, "/yes");
        check(last().contains("2/3"), "vote keeps original threshold");
        effects();
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (String voter : List.of("912001", "912002", "912003"))
                futures.add(pool.submit(() -> { post(A, voter, "/yes"); return null; }));
            for (Future<?> future : futures) future.get(6, TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
        effects("mute " + A + " " + OTHER + " 15");
        replacement.run();
        command("/vote status");
        check(last().contains("没有进行中的投票"), "no state after completion");

        post(B, OWNER, "/on");
        post(B, OWNER, "/toggle vote on");
        post(B, OWNER, "/vote set timeout 10");
        post(B, OWNER, "/vote kick " + TARGET);
        command("/vote set timeout 60");
        command("/vote kick " + OTHER);
        TimerTask activeA = timer(A);
        long deadline = System.currentTimeMillis() + 14000;
        while (host.replies.stream().noneMatch(line -> line.startsWith(B) && line.contains("已超时")) && System.currentTimeMillis() < deadline)
            Thread.sleep(100);
        check(host.replies.stream().anyMatch(line -> line.startsWith(B) && line.contains("已超时")), "real timeout");
        check(timer(A) == activeA, "other group unaffected");
        command("/off");
        int replies = host.replies.size();
        activeA.run();
        post(A, MEMBER, "/yes");
        check(host.replies.size() == replies, "off cancels pending vote");
        effects();
        command("/on");
        command("/vote kick " + TARGET);
        TimerTask unloaded = timer(A);
        call("unLoadPlugin");
        replies = host.replies.size();
        unloaded.run();
        check(host.replies.size() == replies, "no timer feedback after unload");
    }
    public static void main(String[] args) throws Exception {
        QFunRegression tests = new QFunRegression();
        tests.source = args.length == 0 ? "plugin/main.java" : args[0];
        tests.dataDirectory = Files.createTempDirectory("qfun-regression-");
        try {
            tests.start();
            tests.checkCommands();
            tests.checkHelpImage();
            tests.checkMuteEvents();
            tests.checkDelegateUnmute();
            tests.checkOpenChatUnmute();
            tests.checkGroupIsolation();
            tests.checkVoteToggle();
            tests.checkRemovalRoles();
            tests.checkVotes();
            tests.check(tests.host.errors.isEmpty(), "unexpected host errors");
            System.out.println(tests.checks + " QFun regression checks passed");
        } finally {
            if (tests.script != null) tests.call("unLoadPlugin");
            try (java.util.stream.Stream<Path> paths = Files.walk(tests.dataDirectory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList())) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }
}
