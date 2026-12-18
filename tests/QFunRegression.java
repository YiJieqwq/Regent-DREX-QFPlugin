import bsh.Interpreter;
import bsh.This;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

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
    static final AtomicLong messageIds = new AtomicLong(1000);

    public static class Msg {
        public int type = 2;
        public long msgId = messageIds.incrementAndGet(), time = System.currentTimeMillis() / 1000;
        public Object data;
        public String msg, peerUin, userUin;
        public List<String> atList;
        public Map<String,String> atMap;
    }
    public static class AtListOnlyMsg {
        public int type = 2;
        public long msgId, time = System.currentTimeMillis() / 1000;
        public long peerUin = Long.parseLong(A), userUin = Long.parseLong(DELEGATE);
        public String msg;
        public List<String> atList;
    }
    public static class AtMapGetterMsg extends AtListOnlyMsg {
        public Map<String,String> getAtMap() { return Map.of(TARGET, "小 明"); }
    }
    public static class QuoteData {
        public List<QuoteElement> elements = List.of(new QuoteElement());
    }
    public static class QuoteElement {
        public ReplyElement replyElement = new ReplyElement();
    }
    public static class ReplyElement {
        public long replayMsgId;
        public Object senderUin, senderUidStr;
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
        public volatile Consumer<String> onMuteListRead;
        public Map<String,String> roles = Collections.synchronizedMap(new HashMap<>());
        public Set<String> failingRoleLookups = ConcurrentHashMap.newKeySet();
        public volatile BiConsumer<String,String> onUnmute;
        public volatile BiConsumer<String,String> onMute, beforeReply;
        public volatile BiConsumer<String,String> beforeSend;
        public volatile BiConsumer<String,String> beforeMemberInfo;
        public Object getMemberInfo(String group, String uin) {
            BiConsumer<String,String> hook = beforeMemberInfo;
            if (hook != null) hook.accept(group, uin);
            String key = group + "/" + uin;
            if (failingRoleLookups.contains(key)) throw new IllegalStateException("role lookup failed");
            String role = roles.getOrDefault(key, OWNER.equals(uin) ? "ADMIN" : "MEMBER");
            return role == null ? null : new Member(role);
        }
        public List<?> getAllFriend() { return new LinkedList<>(); }
        public List<Muted> getProhibitList(String group) {
            muteListReads.add(group);
            if (muteListUnavailable) return null;
            List<Muted> snapshot = new LinkedList<>(mutes.getOrDefault(group, Collections.emptyList()));
            Consumer<String> reader = onMuteListRead;
            if (reader != null) reader.accept(group);
            return snapshot;
        }
        public void shutUp(String group, String target, long seconds) {
            calls.add("mute " + group + " " + target + " " + seconds);
            BiConsumer<String,String> action = seconds == 0 ? onUnmute : onMute;
            if (action != null) action.accept(group, target);
        }
        public void shutUpAll(String group, boolean on) { calls.add("all " + group + " " + on); }
        public void recallMsg(int type, String group, long id) { calls.add("recall " + type + " " + group + " " + id); }
        public String getUinFromUid(String uid) { return "uid-member".equals(uid) ? MEMBER : null; }
        public void kickGroup(String group, String target, boolean ban) { calls.add("kick " + group + " " + target + " " + ban); }
        public void setGroupMemberTitle(String group, String target, String title) { calls.add("title " + target); }
        public void sendReplyMsg(String group, long id, String content, int type) {
            BiConsumer<String,String> hook = beforeReply;
            if (hook != null) hook.accept(group, content);
            replies.add(group + " " + content);
        }
        public void sendMsg(String group, String content, int type) {
            BiConsumer<String,String> hook = beforeSend;
            if (hook != null) hook.accept(group, content);
            replies.add(group + " " + content);
        }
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
    void postLegacy(AtListOnlyMsg msg) throws Exception {
        msg.msgId = messageIds.incrementAndGet();
        call("onMsg", msg);
    }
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
        AtListOnlyMsg legacy = new AtListOnlyMsg();
        legacy.msg = "/mute " + TARGET + " 30s";
        postLegacy(legacy);
        effects("mute " + A + " " + TARGET + " 30");
        legacy.msg = "/mute @成员 30s";
        legacy.atList = List.of(TARGET);
        postLegacy(legacy);
        effects("mute " + A + " " + TARGET + " 30");
        legacy.msg = "/mute @手写 30s @成员";
        postLegacy(legacy);
        effects();
        legacy.msg = "/mute @小 明 30s 理由里提到 @值班员";
        legacy.atList = List.of(TARGET, REPORTER);
        postLegacy(legacy);
        effects("mute " + A + " " + TARGET + " 30");
        check(last().contains("理由里提到 @值班员"), "mention in reason stays outside the multi-word target");
        legacy.msg = "/mute @小 明\u2005@小 李 45s";
        legacy.atList = List.of(TARGET, OTHER);
        postLegacy(legacy);
        effects("mute " + A + " " + TARGET + " 45", "mute " + A + " " + OTHER + " 45");
        legacy.msg = "/mute @小 明 " + OTHER + " 30s";
        legacy.atList = List.of(TARGET);
        postLegacy(legacy);
        effects();
        legacy.msg = "/mute @小 明 -- 转述 30s";
        postLegacy(legacy);
        effects();
        legacy.msg = "/mute @玩家 912345 30s";
        postLegacy(legacy);
        effects();
        legacy.msg = "/mute " + OTHER + " @玩家 912345 30s";
        postLegacy(legacy);
        effects();
        legacy.msg = "/mute [atUin=" + TARGET + "] @玩家 30s";
        legacy.atList = List.of(OTHER, REPORTER);
        postLegacy(legacy);
        effects();
        message(A, DELEGATE, "/mute @玩家 912345 30s", List.of(TARGET), Map.of(TARGET, "玩家 912345"));
        effects("mute " + A + " " + TARGET + " 30");
        message(A, DELEGATE, "/mute @玩家 912345 30s", List.of(TARGET), Map.of(TARGET, "玩家"));
        effects("mute " + A + " " + TARGET + " 30", "mute " + A + " 912345 30");
        command("/mute [atUin=" + TARGET + "] 912345 30s");
        effects("mute " + A + " " + TARGET + " 30", "mute " + A + " 912345 30");
        AtMapGetterMsg getter = new AtMapGetterMsg();
        getter.msg = "/mute @小 明 30s";
        getter.atList = List.of(TARGET);
        postLegacy(getter);
        effects("mute " + A + " " + TARGET + " 30");
        command("/toggle muteonat on");
        command("/set mutetime 5");
        for (String sender : List.of(MEMBER, DELEGATE, OWNER)) {
            message(A, sender, "@机器人", List.of(OWNER), Map.of(OWNER, "机器人"));
        }
        effects("mute " + A + " " + MEMBER + " 5");
    }

    void checkMuteHostConcurrency() throws Exception {
        String group = "800018";
        post(group, OWNER, "/on");
        CountDownLatch replying = new CountDownLatch(1), releaseReply = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            host.beforeReply = (id, content) -> {
                if (!group.equals(id) || !content.contains("(" + TARGET + ")")) return;
                replying.countDown();
                try {
                    if (!releaseReply.await(10, TimeUnit.SECONDS)) throw new AssertionError("first reply timed out");
                } catch (InterruptedException e) { throw new AssertionError(e); }
            };
            Future<?> first = workers.submit(() -> { post(group, DELEGATE, "/mute " + TARGET + " 15s"); return null; });
            check(replying.await(3, TimeUnit.SECONDS), "first mute reached QQ's reply API");
            Future<?> second = workers.submit(() -> { post(group, DELEGATE, "/mute " + OTHER + " 30s"); return null; });
            second.get(3, TimeUnit.SECONDS);
            effects("mute " + group + " " + TARGET + " 15", "mute " + group + " " + OTHER + " 30");
            releaseReply.countDown();
            first.get(3, TimeUnit.SECONDS);
            host.beforeReply = null;

            post(group, OWNER, "/toggle autoban on");
            CountDownLatch acknowledged = new CountDownLatch(1);
            host.onMute = (id, target) -> {
                Future<?> callback = workers.submit(() -> { call("shutUpGroup", id, target, 45L, OWNER); return null; });
                try {
                    callback.get(3, TimeUnit.SECONDS);
                    acknowledged.countDown();
                } catch (Exception e) { throw new IllegalStateException("QQ could not finish its mute callback", e); }
            };
            post(group, DELEGATE, "/mute " + TARGET + " 45s");
            check(acknowledged.getCount() == 0 && last().contains("禁言成功"), "QQ can wait for a mute callback on another thread");
            effects("mute " + group + " " + TARGET + " 45");
            call("quitGroup", group, TARGET);
            check(banned(group, TARGET), "mute callback updated the group's active mute before quit");
        } finally {
            releaseReply.countDown();
            host.beforeReply = null;
            host.onMute = null;
            workers.shutdown();
            workers.awaitTermination(5, TimeUnit.SECONDS);
            post(group, OWNER, "/off");
        }
    }

    void checkBatchAdmission(boolean unmute) throws Exception {
        String group = "800025", operator = "900025";
        post(group, OWNER, "/on");
        post(group, OWNER, "/admin add " + operator);
        CountDownLatch firstReply = new CountDownLatch(1), resume = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            host.beforeReply = (id, content) -> {
                if (!group.equals(id) || !content.contains("(" + TARGET + ")")) return;
                firstReply.countDown();
                try {
                    if (!resume.await(20, TimeUnit.SECONDS)) throw new AssertionError("batch reply timed out");
                } catch (InterruptedException e) { throw new AssertionError(e); }
            };
            String targets = TARGET + " " + OTHER;
            String batch = unmute ? "/unmute " + targets : "/mute " + targets + " 30s";
            Future<?> operation = workers.submit(() -> { post(group, operator, batch); return null; });
            check(firstReply.await(3, TimeUnit.SECONDS), "batch completed its first target");
            Future<?> revoke = workers.submit(() -> {
                post(group, OWNER, unmute ? "/admin rm " + operator : "/off");
                return null;
            });
            revoke.get(3, TimeUnit.SECONDS);
            resume.countDown();
            operation.get(3, TimeUnit.SECONDS);
            effects("mute " + group + " " + TARGET + (unmute ? " 0" : " 30"));
        } finally {
            resume.countDown();
            workers.shutdown();
            workers.awaitTermination(5, TimeUnit.SECONDS);
            host.beforeReply = null;
            post(group, OWNER, "/on");
            post(group, OWNER, "/admin rm " + operator);
            post(group, OWNER, "/off");
        }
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

    void checkIndependentDelegateFeatures() throws Exception {
        String group = "800071", other = "800072", second = "930072";
        check((Long) call("getDelegateMuteScanIntervalMs") == 60000L
                        && (Long) call("getDelegateBanScanIntervalMs") == 60000L, "both scans default to 60 seconds");
        post(group, OWNER, "/on");
        post(other, OWNER, "/on");
        Path local = ((java.io.File) call("getBanFile", group)).toPath();
        Path remote = ((java.io.File) call("getBanFile", other)).toPath();
        Files.write(local, List.of(DELEGATE, MEMBER, second));
        Files.write(remote, List.of(DELEGATE, second));
        call("addFbanUser", DELEGATE, "first alliance reason");
        call("addFbanUser", second, "second alliance reason");
        Path alliance = ((java.io.File) call("getFbanFile")).toPath();
        String originalBans = Files.readString(alliance);
        call("setGlobalConfig", "unbandelegate_fban", "on"); // An existing v1.8.0 installation may still have this key.
        post(group, OWNER, "/toggle unmutedelegate on");
        awaitRefresh(group);
        TimerTask muteScan = delegateScan(group);
        call("shutUpGroup", group, DELEGATE, 90L, OWNER);
        effects("mute " + group + " " + DELEGATE + " 0");
        call("shutUpGroup", group, DELEGATE, 0L, OWNER);
        check(banned(group, DELEGATE), "unmute-only group preserves its local ban");

        post(group, OWNER, "/toggle unbandelegate on");
        TimerTask banScan = (TimerTask) interpreter.eval("getGroupState(\"" + group + "\").delegateBanScan");
        check(banScan != null && delegateScan(group) == muteScan && !banned(group, DELEGATE) && banned(group, MEMBER),
                "enabling local unban leaves the mute watcher and ordinary-member bans intact");

        // QFun's BeanShell can reuse a top-level block's namespace during source().
        // Restore saved switches before testing any callbacks on the new interpreter.
        call("unLoadPlugin");
        start();
        awaitRefresh(group);
        muteScan = delegateScan(group);
        banScan = (TimerTask) interpreter.eval("getGroupState(\"" + group + "\").delegateBanScan");
        check(muteScan != null && banScan != null, "startup restores both saved delegate scans before chat entry");
        check(delegateScan(other) == null && interpreter.eval("getGroupState(\"" + other + "\").delegateBanScan") == null,
                "startup keeps the other group's scans disabled");
        check((Long) call("getDelegateMuteScanIntervalMs") == 60000L && (Long) call("getDelegateBanScanIntervalMs") == 60000L,
                "restored scans use integer defaults after reading group switches");

        post(group, OWNER, "/toggle unmutedelegate off");
        check(delegateScan(group) == null
                        && banScan == interpreter.eval("getGroupState(\"" + group + "\").delegateBanScan"),
                "disabling unmute leaves the ban watcher active");
        call("shutUpGroup", group, DELEGATE, 90L, OWNER);
        effects();
        Files.write(local, List.of(DELEGATE, MEMBER, second));
        banScan.run();
        check(!banned(group, DELEGATE), "ban watcher clears a local delegate ban without auto-unmute");
        Files.write(local, List.of(DELEGATE, MEMBER, second));
        call("joinGroup", group, DELEGATE);
        check(!banned(group, DELEGATE), "join callback clears a local delegate ban");
        post(group, OWNER, "/admin add " + second);
        check(!banned(group, second) && banned(group, MEMBER) && banned(other, second) && banned(other, DELEGATE),
                "delegate promotion only clears bans in groups with auto-unban enabled");
        check(originalBans.equals(Files.readString(alliance)), "scans, joins and delegate promotion preserve every alliance ban and reason");
        post(group, OWNER, "/toggle unmutedelegate on");
        awaitRefresh(group);
        muteScan = delegateScan(group);
        post(group, OWNER, "/toggle unbandelegate off");
        Files.write(local, List.of(DELEGATE, MEMBER));
        banScan.run();
        check(banned(group, DELEGATE) && muteScan != null && delegateScan(group) == muteScan,
                "disabling unban cancels its pending scan and leaves automatic unmute active");
        post(group, OWNER, "/admin rm " + second);
        call("removeFbanUser", DELEGATE);
        call("removeFbanUser", second);
        call("setGlobalConfig", "unbandelegate_fban", bsh.Primitive.NULL);
        post(group, OWNER, "/off");
        post(other, OWNER, "/off");
        host.errors.removeIf(line -> line.startsWith("代管黑名单自动解除 群=" + group + " 成员="));
        effects();
    }

    void recallQuote(String group, String actor, long original, Object sender, String uid) throws Exception {
        Msg command = new Msg();
        command.peerUin = group;
        command.userUin = actor;
        command.msg = "/recall";
        QuoteData data = new QuoteData();
        ReplyElement quoted = data.elements.get(0).replyElement;
        quoted.replayMsgId = original;
        quoted.senderUin = sender;
        quoted.senderUidStr = uid;
        command.data = data;
        call("onMsg", command);
    }

    void checkReloadAndQuotedRecall() throws Exception {
        String group = "800073";
        int replies = host.replies.size();
        for (String actor : List.of(OWNER, DELEGATE, MEMBER)) post(group, actor, "/reload");
        check(replies == host.replies.size(), "disabled group ignores reload from every role");
        post(group, OWNER, "/on");
        post(group, DELEGATE, "/reload");
        check(last().contains("权限不足"), "only the host can reload the active group's messages");
        post(group, OWNER, "/reload");
        check(last().contains("配置已重新加载"), "enabled host reload receives confirmation");
        long original = -4300000001L;
        Msg saved = new Msg();
        saved.msgId = original;
        saved.peerUin = group;
        saved.userUin = TARGET;
        saved.msg = "普通群消息";
        call("onMsg", saved);
        for (Object protectedSender : Arrays.asList(null, "", 0L, Long.parseLong(OWNER), DELEGATE)) {
            recallQuote(group, DELEGATE, original, protectedSender, null);
            effects();
        }
        recallQuote(group, MEMBER, original, TARGET, null);
        effects();
        recallQuote(group, DELEGATE, 0L, MEMBER, null);
        effects();
        recallQuote(group, DELEGATE, original, Long.parseLong(TARGET), null);
        effects("recall 2 " + group + " " + original);
        post(group, DELEGATE, "/recall 1 " + TARGET);
        check(last().contains("缓存中没有"), "quoted recall evicts the original message from later batch recalls");
        effects();
        recallQuote(group, DELEGATE, original - 1, null, "uid-member");
        effects("recall 2 " + group + " " + (original - 1));
        recallQuote(group, OWNER, original - 2, null, null);
        effects("recall 2 " + group + " " + (original - 2));
        post(group, OWNER, "/off");
        host.errors.removeIf(line -> line.startsWith("撤回引用消息 群=" + group + " msg="));
    }

    void awaitRefresh(String groupId) throws Exception {
        Object group = call("getGroupState", groupId);
        String running = "getGroupState(\"" + groupId + "\").refreshRunning";
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < deadline) {
            synchronized (group) {
                if (!(boolean) interpreter.eval(running)) return;
            }
            Thread.sleep(5);
        }
        throw new AssertionError("initial mute-list refresh did not finish: " + groupId);
    }

    void checkBlockedInitialMuteList() throws Exception {
        String group = "800061", other = "800062";
        for (String id : List.of(group, other)) {
            post(id, OWNER, "/on");
            post(id, OWNER, "/toggle autoban on");
            awaitRefresh(id);
        }
        post(group, OWNER, "/toggle unmutedelegate on");
        awaitRefresh(group);
        call("unLoadPlugin");
        host.mutes.put(other, List.of(new Muted(OTHER, 120)));

        CountDownLatch reading = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch otherGroup = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        host.onMuteListRead = id -> {
            if (other.equals(id)) otherGroup.countDown();
            if (!group.equals(id)) return;
            reading.countDown();
            try { if (!release.await(10, TimeUnit.SECONDS)) throw new AssertionError("initial list read timed out"); }
            catch (InterruptedException e) { throw new AssertionError(e); }
        };
        try {
            Future<?> boot = pool.submit(() -> { start(); return null; });
            check(reading.await(4, TimeUnit.SECONDS), "first group is waiting for its initial list");
            boot.get(3, TimeUnit.SECONDS);
            check(otherGroup.await(3, TimeUnit.SECONDS), "a slow initial list leaves other groups running");
            awaitRefresh(other);
            host.mutes.remove(other); // QQ has removed the departed member before delivering quitGroup.
            call("quitGroup", other, OTHER);
            check(banned(other, OTHER) && delegateScan(other) == null,
                    "reload seeds active mutes in an autoban-only group without arming an unmute watcher");
            Future<?> callbacks = pool.submit(() -> {
                call("chatInterface", 2, group, "test");
                call("shutUpGroup", group, DELEGATE, 90L, OWNER);
                post(group, DELEGATE, "/mute " + TARGET + " 10s");
                call("shutUpGroup", group, DELEGATE, 0L, OWNER);
                return null;
            });
            callbacks.get(3, TimeUnit.SECONDS);
            effects("mute " + group + " " + DELEGATE + " 0", "mute " + group + " " + TARGET + " 10");
            release.countDown();
            awaitRefresh(group);
            awaitRefresh(other);

            // A second join starts a new membership while QQ is returning the old departure's list.
            CountDownLatch leaving = new CountDownLatch(1), finishLeave = new CountDownLatch(1);
            host.mutes.put(group, List.of(new Muted(TARGET, 90)));
            host.onMuteListRead = id -> {
                if (!group.equals(id)) return;
                leaving.countDown();
                try { if (!finishLeave.await(8, TimeUnit.SECONDS)) throw new AssertionError("leave list timed out"); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            };
            try {
                Future<?> quit = pool.submit(() -> { call("quitGroup", group, TARGET); return null; });
                check(leaving.await(3, TimeUnit.SECONDS), "departure reached QQ without a prior mute callback");
                pool.submit(() -> { call("joinGroup", group, TARGET); return null; }).get(3, TimeUnit.SECONDS);
                finishLeave.countDown();
                quit.get(3, TimeUnit.SECONDS);
                check(!banned(group, TARGET), "a stale departure read cannot blacklist a new membership");
            } finally { finishLeave.countDown(); }
        } finally {
            release.countDown();
            host.onMuteListRead = null;
            host.mutes.remove(group);
            host.mutes.remove(other);
            pool.shutdownNow();
            post(group, OWNER, "/off");
            post(other, OWNER, "/off");
        }
    }

    void checkMuteEvents() throws Exception {
        command("/toggle unmutedelegate on");
        awaitRefresh(A);
        host.mutes.put(A, List.of(new Muted("911001", 45)));
        command("/toggle autoban on");
        awaitRefresh(A);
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
        awaitRefresh(A);
        call("quitGroup", A, "911008");
        check(!banned(A, "911008"), "toggle reset");
        call("unLoadPlugin");
        host.mutes.put(A, List.of(new Muted("911009", 45)));
        start();
        awaitRefresh(A);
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
        call("cancelModerationTask", check);
        check.run();
    }
    void advanceUnmuteCheck() throws Exception { advanceUnmuteCheck(A); }

    void checkDelegateUnmute() throws Exception {
        String unmute = "mute " + A + " " + DELEGATE + " 0";
        List<Muted> bothMuted = List.of(new Muted(DELEGATE, 300), new Muted(MEMBER, 300));
        command("/toggle unmutedelegate on");
        awaitRefresh(A);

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
        // The host signals from inside shutUp(). The next check is scheduled only after it returns.
        // Wait for actual confirmation, including the two successive reads of the unmuted list.
        Object groupState = call("getGroupState", A);
        Map<?,?> pending = (Map<?,?>) interpreter.eval("getGroupState(\"" + A + "\").pendingUnmutes");
        boolean confirmed = false;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            synchronized (groupState) { confirmed = !pending.containsKey(DELEGATE); }
            if (confirmed) break;
            Thread.sleep(20);
        }
        check(confirmed, "confirmed from live list without an unmute event");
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
        awaitRefresh(A);
        effects(unmute);
        TimerTask beforeOff = unmuteCheck();
        command("/off");
        beforeOff.run();
        effects();
        command("/on");
        awaitRefresh(A);
        effects(unmute);
        TimerTask beforeLeave = unmuteCheck();
        call("quitGroup", A, DELEGATE);
        beforeLeave.run();
        effects();

        call("unLoadPlugin");
        start();
        awaitRefresh(A);
        effects(unmute);
        TimerTask beforeDisable = unmuteCheck();
        command("/toggle unmutedelegate off");
        beforeDisable.run();
        effects();
        host.mutes.remove(A);
        command("/toggle unmutedelegate on");
        awaitRefresh(A);
        host.mutes.put(A, bothMuted);  // missed mute callback recovered on group chat entry
        call("chatInterface", 1, A, "private");
        effects();
        call("chatInterface", 2, A, "group");
        call("chatInterface", 2, A, "group");
        awaitRefresh(A);
        effects(unmute);
        TimerTask beforeUnload = unmuteCheck();
        call("unLoadPlugin");
        beforeUnload.run();
        effects();
        host.mutes.remove(A);
        start();
        awaitRefresh(A);

        // Some hosts can deliver the zero-duration acknowledgement inside shutUp().
        host.onUnmute = (group, user) -> {
            try { call("shutUpGroup", group, user, 0L, OWNER); }
            catch (Exception e) { throw new RuntimeException(e); }
        };
        call("shutUpGroup", A, DELEGATE, 90L, OWNER);
        effects(unmute);
        check(unmuteCheck() == null, "synchronous acknowledgement schedules no retry");
        host.onUnmute = null;

        ExecutorService callbacks = Executors.newSingleThreadExecutor();
        CountDownLatch ackBeforeReturn = new CountDownLatch(1);
        try {
            host.onUnmute = (group, user) -> {
                Future<?> ack = callbacks.submit(() -> call("shutUpGroup", group, user, 0L, OWNER));
                try {
                    ack.get(3, TimeUnit.SECONDS);
                    ackBeforeReturn.countDown();
                } catch (Exception e) { throw new RuntimeException(e); }
            };
            call("shutUpGroup", A, DELEGATE, 90L, OWNER);
            effects(unmute);
            check(ackBeforeReturn.getCount() == 0 && unmuteCheck() == null,
                    "QQ can wait for another thread to acknowledge an automatic unmute before returning");
        } finally {
            host.onUnmute = null;
            callbacks.shutdownNow();
        }
    }

    TimerTask delegateScan(String groupId) throws Exception {
        return (TimerTask) interpreter.eval("getGroupState(\"" + groupId + "\").delegateMuteScan");
    }

    void checkCommandsDuringMuteScan(boolean verifyRetry) throws Exception {
        String group = "800014";
        post(group, OWNER, "/on");
        post(group, OWNER, "/toggle unmutedelegate on");
        awaitRefresh(group);
        TimerTask scan = delegateScan(group);
        call("cancelModerationTask", scan); // Drive the task manually, independently of wall-clock timing.
        if (verifyRetry) {
            call("shutUpGroup", group, DELEGATE, 300L, OWNER);
            effects("mute " + group + " " + DELEGATE + " 0");
            scan = unmuteCheck(group);
            call("cancelModerationTask", scan);
        }
        host.mutes.put(group, List.of(new Muted(DELEGATE, 300)));
        CountDownLatch reading = new CountDownLatch(1), resume = new CountDownLatch(1);
        host.onMuteListRead = id -> {
            if (!group.equals(id)) return;
            reading.countDown();
            try { resume.await(); }
            catch (InterruptedException e) { throw new AssertionError(e); }
        };
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<?> snapshot = workers.submit(scan);
            check(reading.await(3, TimeUnit.SECONDS), "background task entered the blocked QQ list read");
            Future<?> commands = workers.submit(() -> {
                post(group, DELEGATE, "/mute " + TARGET + " 30s");
                if (verifyRetry) call("shutUpGroup", group, DELEGATE, 0L, OWNER);
                else post(group, OWNER, "/toggle unmutedelegate off");
                return null;
            });
            try { commands.get(3, TimeUnit.SECONDS); }
            catch (TimeoutException e) { throw new AssertionError("pending mute-list read blocked a group command", e); }
            effects("mute " + group + " " + TARGET + " 30");
            if (!verifyRetry) check(delegateScan(group) == null, "commands can stop a watcher while QQ is still reading");
            resume.countDown();
            snapshot.get(3, TimeUnit.SECONDS);
            effects(); // Both a disabled watch and an acknowledged retry must discard the stale mute.
            check(unmuteCheck(group) == null, "stale result did not start another verification");
        } finally {
            resume.countDown();
            workers.shutdown();
            workers.awaitTermination(5, TimeUnit.SECONDS);
            host.onMuteListRead = null;
            host.mutes.remove(group);
            post(group, OWNER, "/off");
        }
    }

    void checkOpenChatUnmute() throws Exception {
        String open = "800011", other = "800012";
        String release = "mute " + open + " " + DELEGATE + " 0";
        List<Muted> muted = List.of(new Muted(DELEGATE, 300), new Muted(MEMBER, 300), new Muted("0", 300));
        post(open, OWNER, "/on");
        post(other, OWNER, "/on");
        call("chatInterface", 2, open, "group");

        // Enter the chat once. Enabling the feature cannot read the list yet.
        String interval = (String) call("getGlobalConfig", "delegate_mute_scan_interval", null);
        call("setGlobalConfig", "delegate_mute_scan_interval", "10");
        host.muteListUnavailable = true;
        post(open, OWNER, "/toggle unmutedelegate on");
        awaitRefresh(open);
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
        check(released.await(15, TimeUnit.SECONDS), "real timer finds a newly muted delegate in a silent, open chat without a callback or re-entry");
        effects(release);
        check(host.mutes.get(open).size() == 1 && MEMBER.equals(host.mutes.get(open).get(0).user)
                && host.mutes.get(other).equals(muted), "ordinary members and the other group's mutes stay intact");
        check(!host.muteListReads.contains(other), "no polling in the group without auto-unmute");
        host.onUnmute = null;

        call("setGlobalConfig", "delegate_mute_scan_interval", interval);
        post(open, OWNER, "/toggle unmutedelegate off");
        int reads = Collections.frequency(host.muteListReads, open);
        first.run();
        check(delegateScan(open) == null && Collections.frequency(host.muteListReads, open) == reads,
                "switching off invalidates even a queued scan");
        host.mutes.remove(open);
        post(open, OWNER, "/toggle unmutedelegate on");
        awaitRefresh(open);
        TimerTask watch = delegateScan(open);
        post(open, OWNER, "/toggle unmutedelegate on");
        awaitRefresh(open);
        call("chatInterface", 2, open, "group");
        awaitRefresh(open);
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
        awaitRefresh(open);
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

    void checkIndependentTimers(String operation) throws Exception {
        String slow = "800031", fast = "800032";
        boolean vote = operation.equals("vote"), retry = operation.equals("retry");
        String interval = (String) call("getGlobalConfig", "delegate_mute_scan_interval", null);
        String voteTimeout = (String) call("getGlobalConfig", "vote_timeout", null);
        CountDownLatch entered = new CountDownLatch(1), resume = new CountDownLatch(1), advanced = new CountDownLatch(1);
        Consumer<String> onHostCall = group -> {
            if (slow.equals(group)) {
                entered.countDown();
                try { if (!resume.await(20, TimeUnit.SECONDS)) throw new AssertionError("blocked " + operation); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            } else if (fast.equals(group) && entered.getCount() == 0L) advanced.countDown();
        };
        try {
            call("setGlobalConfig", "delegate_mute_scan_interval", retry ? "600" : "10");
            for (String group : List.of(slow, fast)) {
                post(group, OWNER, "/on");
                post(group, OWNER, "/toggle " + (vote ? "vote" : "unmutedelegate") + " on");
                awaitRefresh(group);
            }
            if (vote) {
                call("setGlobalConfig", "vote_timeout", "1");
                host.beforeSend = (group, msg) -> { if (msg.contains("已超时")) onHostCall.accept(group); };
                post(slow, OWNER, "/vote mute " + TARGET + " 30s");
            } else {
                host.onMuteListRead = onHostCall;
                if (retry) call("shutUpGroup", slow, DELEGATE, 120L, OWNER);
            }
            check(entered.await(15, TimeUnit.SECONDS), "first group is stalled in its " + operation);
            if (vote) post(fast, OWNER, "/vote mute " + TARGET + " 30s");
            if (retry) call("shutUpGroup", fast, DELEGATE, 120L, OWNER);
            check(advanced.await(15, TimeUnit.SECONDS), "other group's " + operation + " runs before first group returns");
        } finally {
            resume.countDown();
            host.onMuteListRead = null;
            host.beforeSend = null;
            for (String group : List.of(slow, fast)) {
                post(group, OWNER, "/toggle " + (vote ? "vote" : "unmutedelegate") + " off");
                post(group, OWNER, "/off");
            }
            call("setGlobalConfig", "delegate_mute_scan_interval", interval);
            if (vote) call("setGlobalConfig", "vote_timeout", voteTimeout);
        }
        if (retry) effects("mute " + slow + " " + DELEGATE + " 0", "mute " + fast + " " + DELEGATE + " 0");
        else effects();
    }

    void checkTimerLimits() throws Exception {
        Object group = call("getGroupState", "800033"), other = call("getGroupState", "800034");
        CountDownLatch busy = new CountDownLatch(2), release = new CountDownLatch(1);
        CountDownLatch cancelled = new CountDownLatch(1), waiting = new CountDownLatch(1), free = new CountDownLatch(1);
        try {
            for (int i = 0; i < 2; i++) {
                TimerTask slow = new TimerTask() { public void run() {
                    busy.countDown();
                    try { release.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
                }};
                call("scheduleModerationTask", group, slow, 0L, 0L);
            }
            check(busy.await(4, TimeUnit.SECONDS), "two group jobs entered QQ");
            TimerTask discard = new TimerTask() { public void run() { cancelled.countDown(); } };
            call("scheduleModerationTask", group, discard, 0L, 0L);
            call("scheduleModerationTask", group, new TimerTask() { public void run() { waiting.countDown(); } }, 0L, 0L);
            call("scheduleModerationTask", other, new TimerTask() { public void run() { free.countDown(); } }, 0L, 0L);
            check(free.await(4, TimeUnit.SECONDS) && !waiting.await(100, TimeUnit.MILLISECONDS),
                    "one busy group waits and leaves threads for other groups");
            call("cancelModerationTask", discard);
            release.countDown();
            check(waiting.await(4, TimeUnit.SECONDS) && cancelled.getCount() == 1,
                    "a free group slot resumes pending work and skips cancellation");
        } finally { release.countDown(); }
    }

    boolean hasVote(String group) throws Exception {
        return (boolean) interpreter.eval("getGroupState(\"" + group + "\").vote != null");
    }

    void checkVoteStatusEcho() throws Exception {
        String group = "800074";
        post(group, OWNER, "/on");
        post(group, OWNER, "/toggle vote on");
        post(group, OWNER, "/toggle voterecall on");
        BlockingQueue<String> updates = new LinkedBlockingQueue<>();
        host.beforeSend = (id, content) -> { if (group.equals(id)) updates.add(content); };
        try {
            post(group, MEMBER, "/vote mute " + TARGET + " 30s");
            String first = updates.poll(4, TimeUnit.SECONDS);
            check(first != null && first.contains("[atUin=" + MEMBER + "]"), "vote announcement sent");
            post(group, OWNER, first + " 这是我转述的消息");
            Msg echo = new Msg();
            echo.peerUin = group;
            echo.userUin = OWNER;
            echo.msg = first.replace("[atUin=" + MEMBER + "]", "@小 明\u2005");
            echo.atList = List.of(MEMBER, MEMBER);
            echo.atMap = Map.of(MEMBER, "@小 明\u2005");
            call("onMsg", echo);
            post(group, REPORTER, "/yes");
            String update = updates.poll(4, TimeUnit.SECONDS);
            check(update != null && update.contains("2/3"), "second vote updates the announcement");
            effects("recall 2 " + group + " " + echo.msgId);
        } finally {
            host.beforeSend = null;
            post(group, OWNER, "/off");
        }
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

    void checkSlowVoteLookup(boolean alreadyStarted) throws Exception {
        String group = "800021";
        post(group, OWNER, "/on");
        post(group, OWNER, "/toggle vote on");
        post(group, OWNER, "/vote set count 2");
        if (alreadyStarted) post(group, OWNER, "/vote kick " + TARGET);
        CountDownLatch entered = new CountDownLatch(1), resume = new CountDownLatch(1);
        host.beforeMemberInfo = (id, user) -> {
            if (!group.equals(id) || !TARGET.equals(user)) return;
            entered.countDown();
            try { resume.await(); }
            catch (InterruptedException e) { throw new AssertionError(e); }
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> slow = pool.submit(() -> {
                post(group, MEMBER, alreadyStarted ? "/yes" : "/vote kick " + TARGET);
                return null;
            });
            boolean reading = entered.await(3, TimeUnit.SECONDS);
            if (!reading && slow.isDone()) slow.get();
            check(reading, "vote reached QQ member lookup");
            Future<?> toggle = pool.submit(() -> {
                post(group, OWNER, "/toggle vote off");
                if (!alreadyStarted) post(group, OWNER, "/toggle vote on");
                return null;
            });
            toggle.get(3, TimeUnit.SECONDS);
            resume.countDown();
            slow.get(3, TimeUnit.SECONDS);
            check(!hasVote(group), "stale lookup cannot create a vote after off/on");
            effects(); // A slow role check must not remove a member after voting is disabled.
        } finally {
            resume.countDown();
            pool.shutdownNow();
            host.beforeMemberInfo = null;
            post(group, OWNER, "/off");
        }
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
            tests.checkIndependentDelegateFeatures();
            tests.checkReloadAndQuotedRecall();
            tests.checkVoteStatusEcho();
            tests.checkMuteHostConcurrency();
            tests.checkBatchAdmission(false);
            tests.checkBatchAdmission(true);
            tests.checkHelpImage();
            tests.checkMuteEvents();
            tests.checkBlockedInitialMuteList();
            tests.checkDelegateUnmute();
            tests.checkOpenChatUnmute();
            tests.checkCommandsDuringMuteScan(false);
            tests.checkCommandsDuringMuteScan(true);
            for (String operation : List.of("scan", "retry", "vote")) tests.checkIndependentTimers(operation);
            tests.checkTimerLimits();
            tests.checkGroupIsolation();
            tests.checkVoteToggle();
            tests.checkRemovalRoles();
            tests.checkSlowVoteLookup(false);
            tests.checkSlowVoteLookup(true);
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
