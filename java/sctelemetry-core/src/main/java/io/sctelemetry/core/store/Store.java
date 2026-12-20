package io.sctelemetry.core.store;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import io.sctelemetry.core.config.Config;
import io.sctelemetry.core.model.*;
import io.sctelemetry.core.util.Ids;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

/** Persistent config (data.json) + in-memory frame ring-buffers.
 *  Thread-safe via ReadWriteLock. JSON format matches the Node.js implementation. */
public class Store {

    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private final Config config;
    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final long startMs = System.currentTimeMillis();

    private StoreData cfg;
    private final Map<String, ArrayDeque<Frame>> data = new HashMap<>();

    // lookup indexes
    private final Map<String, String> byToken = new HashMap<>();
    private final Map<String, String> byInvite = new HashMap<>();
    private final Map<String, String> byReadKey = new HashMap<>();

    // metrics
    private final List<Long> submits = new ArrayList<>();
    private final List<Long> badCreds = new ArrayList<>();
    private long totalSubmits = 0;
    private long totalBadCreds = 0;

    public Store(Config config) {
        this.config = config;
        this.file = Path.of(config.dataFile);
        this.cfg = read();
        reindex();
    }

    // ---- persistence ----------------------------------------------------

    private StoreData read() {
        try {
            byte[] bytes = Files.readAllBytes(file);
            StoreData loaded = gson.fromJson(new String(bytes, StandardCharsets.UTF_8), StoreData.class);
            if (loaded == null) return new StoreData();
            if (loaded.users == null) loaded.users = new LinkedHashMap<>();
            if (loaded.sources == null) loaded.sources = new LinkedHashMap<>();
            if (loaded.groups == null) loaded.groups = new LinkedHashMap<>();
            if (loaded.members == null) loaded.members = new LinkedHashMap<>();
            return loaded;
        } catch (IOException e) {
            return new StoreData();
        }
    }

    private void save() {
        try {
            Path dir = file.getParent();
            if (dir != null) Files.createDirectories(dir);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            String json = gson.toJson(cfg);
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to save store", e);
        }
    }

    private void reindex() {
        byToken.clear(); byInvite.clear(); byReadKey.clear();
        cfg.sources.values().forEach(s -> byToken.put(s.token, s.id));
        cfg.groups.values().forEach(g -> {
            byInvite.put(g.inviteCode, g.id);
            byReadKey.put(g.readKey, g.id);
        });
    }

    // ---- users ----------------------------------------------------------

    public User upsertUserByDiscord(String discordId, String username, String avatar) {
        lock.writeLock().lock();
        try {
            User user = cfg.users.values().stream()
                    .filter(u -> discordId.equals(u.discordId)).findFirst().orElse(null);
            if (user != null) {
                user.username = username;
                user.avatar = avatar;
            } else {
                user = new User();
                user.id = Ids.id();
                user.discordId = discordId;
                user.username = username;
                user.avatar = avatar;
                user.createdAt = Instant.now().toString();
                cfg.users.put(user.id, user);
            }
            save();
            return user;
        } finally { lock.writeLock().unlock(); }
    }

    public User getUser(String userId) {
        lock.readLock().lock();
        try { return cfg.users.get(userId); }
        finally { lock.readLock().unlock(); }
    }

    // ---- sources --------------------------------------------------------

    public Source createSource(String userId, String name) {
        if (!name.matches("[A-Za-z]+")) throw new IllegalArgumentException("Source name must be letters only.");
        lock.writeLock().lock();
        try {
            Source src = new Source();
            src.id = Ids.id();
            src.userId = userId;
            src.name = name;
            src.token = Ids.secret();
            src.historyLimit = config.defaultHistory;
            src.createdAt = Instant.now().toString();
            cfg.sources.put(src.id, src);
            data.put(src.id, new ArrayDeque<>());
            byToken.put(src.token, src.id);
            save();
            return src;
        } finally { lock.writeLock().unlock(); }
    }

    public Source getSource(String sourceId) {
        lock.readLock().lock();
        try { return cfg.sources.get(sourceId); }
        finally { lock.readLock().unlock(); }
    }

    public Source getSourceByToken(String token) {
        lock.readLock().lock();
        try {
            String id = byToken.get(token);
            return id != null ? cfg.sources.get(id) : null;
        } finally { lock.readLock().unlock(); }
    }

    public Source ownedSource(String userId, String sourceId) {
        Source s = getSource(sourceId);
        return (s != null && userId.equals(s.userId)) ? s : null;
    }

    public List<Source> listSources(String userId) {
        lock.readLock().lock();
        try {
            return cfg.sources.values().stream()
                    .filter(s -> userId.equals(s.userId))
                    .sorted(Comparator.<Source, Long>comparing(s -> lastAtMs(s.id)).reversed()
                            .thenComparing(s -> s.name))
                    .collect(Collectors.toList());
        } finally { lock.readLock().unlock(); }
    }

    public boolean deleteSource(String userId, String sourceId) {
        lock.writeLock().lock();
        try {
            Source s = cfg.sources.get(sourceId);
            if (s == null || !userId.equals(s.userId)) return false;
            byToken.remove(s.token);
            cfg.sources.remove(sourceId);
            data.remove(sourceId);
            cfg.members.values().forEach(list -> list.remove(sourceId));
            save();
            return true;
        } finally { lock.writeLock().unlock(); }
    }

    public boolean setHistoryLimit(String userId, String sourceId, int limit) {
        lock.writeLock().lock();
        try {
            Source s = cfg.sources.get(sourceId);
            if (s == null || !userId.equals(s.userId)) return false;
            int clamped = Math.max(1, Math.min(config.maxHistory, limit == 0 ? config.defaultHistory : limit));
            s.historyLimit = clamped;
            ArrayDeque<Frame> hist = data.computeIfAbsent(sourceId, k -> new ArrayDeque<>());
            while (hist.size() > clamped) hist.pollFirst();
            save();
            return true;
        } finally { lock.writeLock().unlock(); }
    }

    public String rotateSourceToken(String userId, String sourceId) {
        lock.writeLock().lock();
        try {
            Source s = cfg.sources.get(sourceId);
            if (s == null || !userId.equals(s.userId)) return null;
            byToken.remove(s.token);
            s.token = Ids.secret();
            byToken.put(s.token, s.id);
            save();
            return s.token;
        } finally { lock.writeLock().unlock(); }
    }

    // ---- data (in-memory) -----------------------------------------------

    public boolean addData(String sourceId, JsonElement frame) {
        lock.writeLock().lock();
        try {
            Source s = cfg.sources.get(sourceId);
            if (s == null) return false;
            ArrayDeque<Frame> hist = data.computeIfAbsent(sourceId, k -> new ArrayDeque<>());
            Frame f = new Frame();
            f.at = Instant.now().toString();
            f.frame = frame;
            f.size = gson.toJson(frame).getBytes(StandardCharsets.UTF_8).length;
            hist.addLast(f);
            int limit = s.historyLimit > 0 ? s.historyLimit : config.defaultHistory;
            while (hist.size() > limit) hist.pollFirst();
            recordSubmit();
            return true;
        } finally { lock.writeLock().unlock(); }
    }

    public List<Frame> history(String sourceId) {
        lock.readLock().lock();
        try {
            ArrayDeque<Frame> hist = data.get(sourceId);
            return hist != null ? new ArrayList<>(hist) : Collections.emptyList();
        } finally { lock.readLock().unlock(); }
    }

    public Frame nthLatest(String sourceId, int n) {
        lock.readLock().lock();
        try {
            ArrayDeque<Frame> hist = data.get(sourceId);
            if (hist == null || hist.isEmpty()) return null;
            List<Frame> list = new ArrayList<>(hist);
            int idx = list.size() - n;
            return idx >= 0 ? list.get(idx) : null;
        } finally { lock.readLock().unlock(); }
    }

    public Frame latest(String sourceId) { return nthLatest(sourceId, 1); }

    private long lastAtMs(String sourceId) {
        Frame f = latest(sourceId);
        return f != null ? Instant.parse(f.at).toEpochMilli() : 0L;
    }

    public long sourceBytes(String sourceId) {
        lock.readLock().lock();
        try {
            ArrayDeque<Frame> hist = data.get(sourceId);
            return hist == null ? 0 : hist.stream().mapToLong(f -> f.size).sum();
        } finally { lock.readLock().unlock(); }
    }

    public long lastMsgBytes(String sourceId) {
        lock.readLock().lock();
        try {
            ArrayDeque<Frame> hist = data.get(sourceId);
            return (hist == null || hist.isEmpty()) ? 0 : hist.peekLast().size;
        } finally { lock.readLock().unlock(); }
    }

    public long totalDataBytes() {
        lock.readLock().lock();
        try { return data.keySet().stream().mapToLong(this::sourceBytes).sum(); }
        finally { lock.readLock().unlock(); }
    }

    public long totalFrames() {
        lock.readLock().lock();
        try { return data.values().stream().mapToLong(ArrayDeque::size).sum(); }
        finally { lock.readLock().unlock(); }
    }

    // ---- groups ---------------------------------------------------------

    public Group createGroup(String userId, String name) {
        lock.writeLock().lock();
        try {
            Group g = new Group();
            g.id = Ids.id();
            g.name = (name != null && !name.isBlank()) ? name.substring(0, Math.min(60, name.length())) : "group";
            g.ownerId = userId;
            g.inviteCode = Ids.inviteCode();
            g.readKey = Ids.secret();
            g.createdAt = Instant.now().toString();
            cfg.groups.put(g.id, g);
            cfg.members.put(g.id, new ArrayList<>());
            byInvite.put(g.inviteCode, g.id);
            byReadKey.put(g.readKey, g.id);
            save();
            return g;
        } finally { lock.writeLock().unlock(); }
    }

    public Group getGroup(String groupId) {
        lock.readLock().lock();
        try { return cfg.groups.get(groupId); }
        finally { lock.readLock().unlock(); }
    }

    public Group getGroupByInvite(String code) {
        lock.readLock().lock();
        try { String id = byInvite.get(code); return id != null ? cfg.groups.get(id) : null; }
        finally { lock.readLock().unlock(); }
    }

    public Group getGroupByReadKey(String key) {
        lock.readLock().lock();
        try { String id = byReadKey.get(key); return id != null ? cfg.groups.get(id) : null; }
        finally { lock.readLock().unlock(); }
    }

    public List<String> memberSourceIds(String groupId) {
        lock.readLock().lock();
        try {
            List<String> list = cfg.members.get(groupId);
            return list != null ? new ArrayList<>(list) : Collections.emptyList();
        } finally { lock.readLock().unlock(); }
    }

    public List<Source> memberSources(String groupId) {
        return memberSourceIds(groupId).stream()
                .map(this::getSource).filter(Objects::nonNull).collect(Collectors.toList());
    }

    public List<String> memberUserIds(String groupId) {
        return memberSources(groupId).stream()
                .map(s -> s.userId).distinct().collect(Collectors.toList());
    }

    public int groupSourceCount(String groupId) { return memberSourceIds(groupId).size(); }
    public int groupAccountCount(String groupId) { return memberUserIds(groupId).size(); }

    public List<Group> groupsForUser(String userId) {
        lock.readLock().lock();
        try {
            Set<String> mine = listSources(userId).stream().map(s -> s.id).collect(Collectors.toSet());
            return cfg.groups.values().stream()
                    .filter(g -> userId.equals(g.ownerId)
                            || memberSourceIds(g.id).stream().anyMatch(mine::contains))
                    .sorted(Comparator.comparing((Group g) -> g.createdAt).reversed())
                    .collect(Collectors.toList());
        } finally { lock.readLock().unlock(); }
    }

    public boolean canViewGroup(String userId, String groupId) {
        Group g = getGroup(groupId);
        if (g == null) return false;
        if (userId.equals(g.ownerId)) return true;
        Set<String> mine = listSources(userId).stream().map(s -> s.id).collect(Collectors.toSet());
        return memberSourceIds(groupId).stream().anyMatch(mine::contains);
    }

    public boolean addSourceToGroup(String groupId, String sourceId) {
        lock.writeLock().lock();
        try {
            List<String> list = cfg.members.computeIfAbsent(groupId, k -> new ArrayList<>());
            if (!list.contains(sourceId)) { list.add(sourceId); save(); }
            return true;
        } finally { lock.writeLock().unlock(); }
    }

    public boolean removeSourceFromGroup(String userId, String groupId, String sourceId) {
        lock.writeLock().lock();
        try {
            Group g = cfg.groups.get(groupId);
            Source src = cfg.sources.get(sourceId);
            if (g == null || src == null) return false;
            if (!userId.equals(g.ownerId) && !userId.equals(src.userId)) return false;
            List<String> list = cfg.members.getOrDefault(groupId, Collections.emptyList());
            if (list.remove(sourceId)) save();
            return true;
        } finally { lock.writeLock().unlock(); }
    }

    public boolean deleteGroup(String userId, String groupId) {
        lock.writeLock().lock();
        try {
            Group g = cfg.groups.get(groupId);
            if (g == null || !userId.equals(g.ownerId)) return false;
            byInvite.remove(g.inviteCode);
            byReadKey.remove(g.readKey);
            cfg.groups.remove(groupId);
            cfg.members.remove(groupId);
            save();
            return true;
        } finally { lock.writeLock().unlock(); }
    }

    public String rotateReadKey(String userId, String groupId) {
        lock.writeLock().lock();
        try {
            Group g = cfg.groups.get(groupId);
            if (g == null || !userId.equals(g.ownerId)) return null;
            byReadKey.remove(g.readKey);
            g.readKey = Ids.secret();
            byReadKey.put(g.readKey, g.id);
            save();
            return g.readKey;
        } finally { lock.writeLock().unlock(); }
    }

    public boolean setGroupOwner(String userId, String groupId, String newOwnerId) {
        lock.writeLock().lock();
        try {
            Group g = cfg.groups.get(groupId);
            if (g == null || !userId.equals(g.ownerId)) return false;
            if (!memberUserIds(groupId).contains(newOwnerId)) return false;
            g.ownerId = newOwnerId;
            save();
            return true;
        } finally { lock.writeLock().unlock(); }
    }

    public String groupSourceKey(Source source) {
        User u = getUser(source.userId);
        String uname = (u != null ? u.username : "user").replaceAll("[^A-Za-z0-9]+", "");
        return uname + "_" + source.name;
    }

    // ---- metrics --------------------------------------------------------

    public void recordSubmit() {
        lock.writeLock().lock();
        try { totalSubmits++; submits.add(System.currentTimeMillis()); trim(); }
        finally { lock.writeLock().unlock(); }
    }

    public void recordBadCred() {
        lock.writeLock().lock();
        try { totalBadCreds++; badCreds.add(System.currentTimeMillis()); trim(); }
        finally { lock.writeLock().unlock(); }
    }

    private void trim() {
        long cut = System.currentTimeMillis() - 65_000;
        submits.removeIf(t -> t < cut);
        badCreds.removeIf(t -> t < cut);
    }

    private long countIn(List<Long> arr, long ms) {
        long cut = System.currentTimeMillis() - ms;
        return arr.stream().filter(t -> t >= cut).count();
    }

    public Stats stats() {
        lock.readLock().lock();
        try {
            return new Stats(
                    cfg.users.size(), cfg.sources.size(), cfg.groups.size(),
                    totalFrames(), totalDataBytes(),
                    totalSubmits, totalBadCreds,
                    countIn(submits, 5_000), countIn(submits, 60_000), countIn(badCreds, 60_000),
                    (System.currentTimeMillis() - startMs) / 1000L
            );
        } finally { lock.readLock().unlock(); }
    }

    public record Stats(long users, long sources, long groups, long frames, long dataBytes,
                        long totalSubmits, long totalBadCreds,
                        long submits5s, long submits1m, long badCreds1m, long uptimeSec) {}
}
