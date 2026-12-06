package com.godex.gxfps;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * v6 same-Wi-Fi LAN multiplayer (up to 8 players) over plain UDP. No internet or server is needed.
 *
 * Topology: one phone HOSTS (authoritative for bots, zone, plane route, scores); up to 7 CLIENTS join.
 * Every peer simulates its own player and streams its state at 20 Hz. Hits on a remote human or
 * a host bot are sent as HIT messages; the owner applies the damage. Bots are host-simulated and
 * streamed to each client (only the ones near that client, so 100-player squad BR stays small).
 *
 * Modes: Level.MODE_CLASH_TDM -> 4v4 TDM (humans fill ALPHA, then BRAVO; bots top up BRAVO to 4)
 *        Level.MODE_CLASSIC_BR -> squad BR (all humans in one squad vs 92+ bots)
 */
public final class LanSession {

    public static final int PORT = 47801;
    public static final int MAX_PLAYERS = 8;
    private static final int MAGIC = 0x47584C4E; // 'GXLN'
    private static final byte T_HELLO = 1, T_JOIN = 2, T_WELCOME = 3, T_ROSTER = 4, T_START = 5,
            T_STATE = 6, T_BOTS = 7, T_HIT = 8, T_DMG = 9, T_FEED = 10, T_WORLD = 11, T_LEAVE = 12,
            T_END = 13, T_OPEN = 14, T_KILL = 15;

    public static final class Peer {
        public int id;               // 0 = host
        public String name = "Player";
        public int team;             // 0 = ALPHA, 1 = BRAVO
        public InetSocketAddress addr;
        public long lastHeard;
        public boolean ready;
        // latest replicated state
        public float x, y, z, yaw, pitch, speed, crouch, prone;
        public int weapon, hp = 100, air, kills;
        public boolean alive = true, firing;
    }

    public static final class HostInfo {
        public String name;
        public int mode, count;
        public InetSocketAddress addr;
        public long seen;
    }

    private final GameState gs;
    private final Context ctx;
    private DatagramSocket sock;
    private Thread rxThread;
    private volatile boolean running;
    private WifiManager.MulticastLock mlock;

    public volatile boolean active;      // in a session (lobby or match)
    public boolean isHost;
    public int myId;
    public int myTeam;
    public int mode = Level.MODE_CLASH_TDM;
    public long seed;
    public String myName;
    public volatile String status = "";
    public final List<Peer> peers = new ArrayList<Peer>();       // everyone except me
    public final List<HostInfo> hosts = new ArrayList<HostInfo>(); // discovered games
    public int teamScoreA, teamScoreB;
    public static final int TDM_TARGET = 30;

    /** Messages are parsed on the rx thread and applied on the game thread (inside gs lock). */
    private final ConcurrentLinkedQueue<byte[]> inbox = new ConcurrentLinkedQueue<byte[]>();
    private final ConcurrentLinkedQueue<InetSocketAddress> inboxFrom = new ConcurrentLinkedQueue<InetSocketAddress>();
    private float helloT, stateT, botsT, worldT;
    private final ByteBuffer tx = ByteBuffer.allocate(1400);
    private InetSocketAddress hostAddr;

    public LanSession(Context ctx, GameState gs) {
        this.ctx = ctx.getApplicationContext();
        this.gs = gs;
        myName = "GX_" + (1000 + (int) (Math.random() * 8999));
    }

    // ------------------------------------------------------------------ lifecycle
    private boolean openSocket() {
        if (sock != null) return true;
        try {
            sock = new DatagramSocket(null);
            sock.setReuseAddress(true);
            sock.setBroadcast(true);
            sock.bind(new InetSocketAddress(PORT));
            sock.setSoTimeout(250);
        } catch (Throwable t) {
            try {
                sock = new DatagramSocket();          // port busy: any port (discovery still works as client)
                sock.setBroadcast(true);
                sock.setSoTimeout(250);
            } catch (Throwable t2) {
                status = "Network unavailable - connect to Wi-Fi";
                sock = null;
                return false;
            }
        }
        try {
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) { mlock = wm.createMulticastLock("gx-lan"); mlock.setReferenceCounted(false); mlock.acquire(); }
        } catch (Throwable ignored) {}
        running = true;
        rxThread = new Thread(new Runnable() {
            @Override public void run() { rxLoop(); }
        }, "gx-lan-rx");
        rxThread.setDaemon(true);
        rxThread.start();
        return true;
    }

    public synchronized void host(int lanMode) {
        close();
        if (!openSocket()) return;
        isHost = true;
        active = true;
        myId = 0;
        myTeam = 0;
        mode = lanMode;
        seed = System.nanoTime();
        peers.clear();
        teamScoreA = teamScoreB = 0;
        status = "Hosting on " + localIp() + "  -  waiting for players";
    }

    public synchronized void browse() {
        close();
        if (!openSocket()) return;
        isHost = false;
        active = false;
        hosts.clear();
        status = "Searching for games on this Wi-Fi...";
    }

    public synchronized void join(HostInfo h) {
        hostAddr = h.addr;
        tx.clear();
        header(T_JOIN);
        putStr(myName);
        send(hostAddr);
        status = "Joining " + h.name + "...";
    }

    public synchronized void close() {
        if (active) {
            tx.clear(); header(T_LEAVE); tx.put((byte) myId);
            broadcastToPeers();
        }
        running = false;
        active = false;
        if (sock != null) { try { sock.close(); } catch (Throwable ignored) {} }
        sock = null;
        if (mlock != null) { try { mlock.release(); } catch (Throwable ignored) {} mlock = null; }
        peers.clear();
        hosts.clear();
        // remote puppets are removed by GameState when the match ends
    }

    public int playerCount() { return peers.size() + 1; }

    /** Host pressed START in the LAN lobby. */
    public synchronized void hostStart() {
        if (!isHost) return;
        seed = System.nanoTime();
        assignTeams();
        tx.clear();
        header(T_START);
        tx.put((byte) mode);
        tx.putLong(seed);
        tx.put((byte) myTeam);
        tx.put((byte) peers.size());
        for (Peer p : peers) { tx.put((byte) p.id); tx.put((byte) p.team); }
        broadcastToPeers();
        beginMatch();
    }

    private void assignTeams() {
        if (mode == Level.MODE_CLASSIC_BR) {
            myTeam = 0;
            for (Peer p : peers) p.team = 0;
            return;
        }
        int n = 0;
        myTeam = 0; n++;
        for (Peer p : peers) { p.team = n < 4 ? 0 : 1; n++; }
    }

    private void beginMatch() {
        teamScoreA = teamScoreB = 0;
        for (Peer p : peers) { p.alive = true; p.hp = 100; p.kills = 0; }
        gs.beginLanMatch(this);
    }

    // ------------------------------------------------------------------ per frame (game thread, gs locked)
    public void update(float dt) {
        if (sock == null) return;
        // drain inbox
        byte[] msg;
        while ((msg = inbox.poll()) != null) {
            InetSocketAddress from = inboxFrom.poll();
            try { handle(ByteBuffer.wrap(msg), from); } catch (Throwable ignored) {}
        }
        long now = System.currentTimeMillis();
        // discovery beacons + roster
        helloT -= dt;
        if (isHost && active && helloT <= 0f) {
            helloT = 0.8f;
            tx.clear(); header(T_HELLO); putStr(myName); tx.put((byte) mode); tx.put((byte) playerCount());
            sendBroadcast();
            sendRoster();
        }
        if (!isHost) {
            for (int i = hosts.size() - 1; i >= 0; i--) if (now - hosts.get(i).seen > 4000) hosts.remove(i);
        }
        // peer timeouts
        for (int i = peers.size() - 1; i >= 0; i--) {
            Peer p = peers.get(i);
            if (now - p.lastHeard > 8000 && p.lastHeard > 0) {
                gs.removeRemotePeer(p.id);
                peers.remove(i);
                gs.showBanner(p.name + " left the match");
            }
        }
        if (!active || gs.screen != GameState.SCREEN_PLAYING) return;
        stateT -= dt;
        if (stateT <= 0f) { stateT = 0.05f; sendMyState(); }
        if (isHost) {
            botsT -= dt;
            if (botsT <= 0f) { botsT = 0.1f; sendBots(); }
            worldT -= dt;
            if (worldT <= 0f) { worldT = 0.5f; sendWorld(); }
        }
    }

    // ------------------------------------------------------------------ outgoing
    private void header(byte type) { tx.putInt(MAGIC); tx.put(type); }

    private void putStr(String s) {
        byte[] b;
        try { b = s.getBytes("UTF-8"); } catch (Throwable t) { b = new byte[0]; }
        int n = Math.min(24, b.length);
        tx.put((byte) n);
        tx.put(b, 0, n);
    }

    private static String getStr(ByteBuffer b) {
        int n = b.get() & 0xFF;
        byte[] a = new byte[n];
        b.get(a);
        try { return new String(a, "UTF-8"); } catch (Throwable t) { return "?"; }
    }

    private void send(InetSocketAddress to) {
        if (sock == null || to == null) return;
        try { sock.send(new DatagramPacket(tx.array(), tx.position(), to)); } catch (Throwable ignored) {}
    }

    private void broadcastToPeers() {
        if (isHost) { for (Peer p : peers) send(p.addr); }
        else send(hostAddr);
    }

    private void sendBroadcast() {
        try { send(new InetSocketAddress(InetAddress.getByName("255.255.255.255"), PORT)); } catch (Throwable ignored) {}
        try {
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wm.getDhcpInfo() != null) {
                int ip = wm.getDhcpInfo().ipAddress, mask = wm.getDhcpInfo().netmask;
                if (mask == 0) mask = 0x00FFFFFF;
                int bc = (ip & mask) | ~mask;
                byte[] q = {(byte) bc, (byte) (bc >> 8), (byte) (bc >> 16), (byte) (bc >> 24)};
                send(new InetSocketAddress(InetAddress.getByAddress(q), PORT));
            }
        } catch (Throwable ignored) {}
    }

    private void sendRoster() {
        tx.clear(); header(T_ROSTER);
        tx.put((byte) mode);
        tx.put((byte) (peers.size() + 1));
        tx.put((byte) 0); putStr(myName); tx.put((byte) myTeam);
        for (Peer p : peers) { tx.put((byte) p.id); putStr(p.name); tx.put((byte) p.team); }
        for (Peer p : peers) send(p.addr);
    }

    private void sendMyState() {
        tx.clear(); header(T_STATE);
        tx.put((byte) myId);
        tx.putFloat(gs.posX); tx.putFloat(gs.posY); tx.putFloat(gs.posZ);
        tx.putFloat(gs.tppBlend > 0.5f ? gs.bodyYaw : gs.yaw); tx.putFloat(gs.pitch);
        tx.put((byte) (gs.playerSpeedBlend * 100)); tx.put((byte) (gs.crouchBlend * 100)); tx.put((byte) (gs.proneBlend * 100));
        tx.put((byte) gs.currentWeapon);
        tx.put((byte) Math.max(0, gs.hp));
        tx.put((byte) gs.airPhase);
        int fl = (gs.hp > 0 ? 1 : 0) | (gs.muzzleTimer > 0f ? 2 : 0);
        tx.put((byte) fl);
        tx.putShort((short) gs.kills);
        if (isHost) { for (Peer p : peers) send(p.addr); }
        else {
            // clients also send straight to the other clients (lower latency); host relays nothing
            send(hostAddr);
            for (Peer p : peers) if (p.id != 0 && p.addr != null) send(p.addr);
        }
    }

    private void sendBots() {
        for (Peer p : peers) {
            tx.clear(); header(T_BOTS);
            int countPos = tx.position();
            tx.put((byte) 0);
            int n = 0;
            float r2 = (gs.map.terrain != null ? 280f : 500f);
            r2 *= r2;
            for (int i = 0; i < gs.enemies.size() && n < 44; i++) {
                GameState.Enemy e = gs.enemies.get(i);
                if (e.remote) continue;
                float dx = e.x - p.x, dz = e.z - p.z;
                if (e.airPhase == GameState.AIR_NONE && dx * dx + dz * dz > r2) continue;
                if (e.airPhase == GameState.AIR_PLANE) continue;
                tx.putShort((short) e.netId);
                tx.putFloat(e.x); tx.putFloat(e.visualY); tx.putFloat(e.z);
                tx.put((byte) (wrap(e.yaw) / 6.2832f * 255f));
                tx.put((byte) (e.aimPitch * 100));
                tx.put((byte) (Math.min(1.1f, e.speedBlend) * 100));
                tx.put((byte) (e.crouchBlend * 100));
                tx.put((byte) (e.weaponType | (e.type << 4)));
                tx.put((byte) Math.max(0, Math.min(127, (int) e.hp)));
                int fl = (e.alive ? 1 : 0) | (e.muzzleFlash > 0f ? 2 : 0) | (e.airPhase << 2) | (e.team << 4);
                tx.put((byte) fl);
                n++;
            }
            tx.put(countPos, (byte) n);
            send(p.addr);
        }
    }

    private static float wrap(float a) {
        a %= 6.2832f;
        if (a < 0) a += 6.2832f;
        return a;
    }

    private void sendWorld() {
        tx.clear(); header(T_WORLD);
        tx.putShort((short) gs.brAlive);
        tx.putShort((short) teamScoreA); tx.putShort((short) teamScoreB);
        BattleRoyale br = gs.br;
        tx.put((byte) (br != null ? 1 : 0));
        if (br != null) {
            BattleRoyale.Zone z = br.zone;
            tx.put((byte) z.phase); tx.put((byte) (z.shrinking ? 1 : 0));
            tx.putFloat(z.cx); tx.putFloat(z.cz); tx.putFloat(z.r);
            tx.putFloat(z.nx); tx.putFloat(z.nz); tx.putFloat(z.nr);
            tx.putFloat(z.timer); tx.putFloat(z.dps);
            tx.putFloat(br.planeAx); tx.putFloat(br.planeAz); tx.putFloat(br.planeBx); tx.putFloat(br.planeBz);
            tx.putFloat(br.planeT);
            int nd = Math.min(4, br.drops.size());
            tx.put((byte) nd);
            for (int i = 0; i < nd; i++) {
                BattleRoyale.Airdrop d = br.drops.get(i);
                tx.putFloat(d.x); tx.putFloat(d.y); tx.putFloat(d.z);
                tx.put((byte) ((d.landed ? 1 : 0) | (d.opened ? 2 : 0)));
            }
        }
        for (Peer p : peers) send(p.addr);
    }

    /** Local player hit a remote entity (human puppet or host bot). */
    public void sendHit(GameState.Enemy target, float dmg, boolean headshot) {
        tx.clear(); header(T_HIT);
        tx.put((byte) myId);
        tx.put((byte) (target.netBot ? 1 : 0));
        tx.putShort((short) target.netId);
        tx.putFloat(dmg);
        tx.put((byte) (headshot ? 1 : 0));
        tx.put((byte) gs.currentWeapon);
        if (target.netBot) send(hostAddr);
        else {
            Peer p = peer(target.netId);
            if (p != null) send(p.addr);
        }
    }

    /** Host: one of its bots hit a remote human. */
    public void sendBotDamage(int peerId, int dmg, boolean headshot, String botName) {
        Peer p = peer(peerId);
        if (p == null) return;
        tx.clear(); header(T_DMG);
        tx.put((byte) dmg); tx.put((byte) (headshot ? 1 : 0));
        putStr(botName);
        send(p.addr);
    }

    /** Anyone: report a kill line (host re-broadcasts to everyone and keeps score). */
    public void sendKill(String killer, String victim, String how, int killerTeam, boolean victimHuman) {
        tx.clear(); header(T_KILL);
        putStr(killer); putStr(victim); putStr(how);
        tx.put((byte) killerTeam); tx.put((byte) (victimHuman ? 1 : 0));
        if (isHost) { applyKill(killer, victim, how, killerTeam); relayFeed(killer, victim, how, -1); }
        else send(hostAddr);
    }

    private void relayFeed(String k, String v, String how, int exceptId) {
        tx.clear(); header(T_FEED);
        putStr(k); putStr(v); putStr(how);
        tx.putShort((short) teamScoreA); tx.putShort((short) teamScoreB);
        for (Peer p : peers) if (p.id != exceptId) send(p.addr);
    }

    private void applyKill(String k, String v, String how, int killerTeam) {
        if (mode == Level.MODE_CLASH_TDM) {
            if (killerTeam == 0) teamScoreA++; else teamScoreB++;
            if (teamScoreA >= TDM_TARGET || teamScoreB >= TDM_TARGET) endMatch(teamScoreA >= TDM_TARGET ? 0 : 1);
        }
    }

    public void sendOpenCrate(int idx) {
        tx.clear(); header(T_OPEN); tx.put((byte) idx);
        send(hostAddr);
    }

    /** Host: match over. winnerTeam = team id that won (squad BR: 0). */
    public void endMatch(int winnerTeam) {
        tx.clear(); header(T_END); tx.put((byte) winnerTeam);
        for (Peer p : peers) send(p.addr);
        gs.onLanMatchEnd(winnerTeam == myTeam);
    }

    public Peer peer(int id) {
        for (Peer p : peers) if (p.id == id) return p;
        return null;
    }

    // ------------------------------------------------------------------ incoming
    private void rxLoop() {
        byte[] buf = new byte[1500];
        while (running) {
            try {
                DatagramSocket s = sock;
                if (s == null) break;
                DatagramPacket pk = new DatagramPacket(buf, buf.length);
                s.receive(pk);
                if (pk.getLength() < 5) continue;
                byte[] copy = new byte[pk.getLength()];
                System.arraycopy(pk.getData(), pk.getOffset(), copy, 0, pk.getLength());
                if (ByteBuffer.wrap(copy).getInt() != MAGIC) continue;
                inboxFrom.add(new InetSocketAddress(pk.getAddress(), pk.getPort()));
                inbox.add(copy);
                while (inbox.size() > 400) { inbox.poll(); inboxFrom.poll(); }
            } catch (java.net.SocketTimeoutException te) {
                // loop
            } catch (Throwable t) {
                if (!running) break;
            }
        }
    }

    private boolean isSelf(InetSocketAddress from) {
        try {
            String me = localIp();
            return from.getAddress().getHostAddress().equals(me) && sock != null && from.getPort() == sock.getLocalPort();
        } catch (Throwable t) { return false; }
    }

    private void handle(ByteBuffer b, InetSocketAddress from) {
        b.getInt();
        byte type = b.get();
        long now = System.currentTimeMillis();
        switch (type) {
            case T_HELLO: {
                if (isHost || active || isSelf(from)) return;
                String name = getStr(b);
                int m = b.get(), cnt = b.get();
                HostInfo h = null;
                for (HostInfo hi : hosts) if (hi.addr.equals(from)) h = hi;
                if (h == null) { h = new HostInfo(); h.addr = from; hosts.add(h); }
                h.name = name; h.mode = m; h.count = cnt; h.seen = now;
                status = hosts.size() + " game(s) found - tap one to join";
                break;
            }
            case T_JOIN: {
                if (!isHost) return;
                String name = getStr(b);
                Peer p = null;
                for (Peer q : peers) if (q.addr.equals(from)) p = q;
                if (p == null) {
                    if (playerCount() >= MAX_PLAYERS || gs.screen == GameState.SCREEN_PLAYING) return;
                    p = new Peer();
                    p.id = nextId();
                    p.addr = from;
                    peers.add(p);
                    gs.sound.uiConfirm();
                }
                p.name = name;
                p.lastHeard = now;
                assignTeams();
                tx.clear(); header(T_WELCOME); tx.put((byte) p.id); tx.put((byte) mode); tx.put((byte) p.team);
                send(from);
                sendRoster();
                status = "Hosting  -  " + playerCount() + "/" + MAX_PLAYERS + " players";
                break;
            }
            case T_WELCOME: {
                if (isHost) return;
                myId = b.get();
                mode = b.get();
                myTeam = b.get();
                hostAddr = from;
                active = true;
                status = "Joined! Waiting for host to start...";
                gs.sound.uiConfirm();
                break;
            }
            case T_ROSTER: {
                if (isHost) return;
                mode = b.get();
                int n = b.get();
                List<Peer> keep = new ArrayList<Peer>();
                for (int i = 0; i < n; i++) {
                    int id = b.get();
                    String nm = getStr(b);
                    int team = b.get();
                    if (id == myId) { myTeam = team; continue; }
                    Peer p = peer(id);
                    if (p == null) { p = new Peer(); p.id = id; }
                    p.name = nm; p.team = team;
                    if (id == 0) p.addr = hostAddr;
                    p.lastHeard = now;
                    keep.add(p);
                }
                peers.clear();
                peers.addAll(keep);
                break;
            }
            case T_START: {
                if (isHost) return;
                mode = b.get();
                seed = b.getLong();
                int hostTeam = b.get();
                Peer hp = peer(0);
                if (hp != null) hp.team = hostTeam;
                int n = b.get();
                for (int i = 0; i < n; i++) {
                    int id = b.get(), team = b.get();
                    if (id == myId) myTeam = team;
                    Peer p = peer(id);
                    if (p != null) p.team = team;
                }
                beginMatch();
                break;
            }
            case T_STATE: {
                int id = b.get();
                if (id == myId) return;
                Peer p = peer(id);
                if (p == null) return;
                if (!isHost && id != 0 && p.addr == null) p.addr = from;
                if (isHost) p.addr = from;
                p.lastHeard = now;
                p.x = b.getFloat(); p.y = b.getFloat(); p.z = b.getFloat();
                p.yaw = b.getFloat(); p.pitch = b.getFloat();
                p.speed = (b.get() & 0xFF) / 100f; p.crouch = (b.get() & 0xFF) / 100f; p.prone = (b.get() & 0xFF) / 100f;
                p.weapon = b.get(); p.hp = b.get() & 0xFF; p.air = b.get();
                int fl = b.get();
                p.alive = (fl & 1) != 0;
                p.firing = (fl & 2) != 0;
                p.kills = b.getShort();
                gs.applyRemotePeer(p, p.team != myTeam || mode == Level.MODE_CLASH_TDM && p.team != myTeam);
                break;
            }
            case T_BOTS: {
                if (isHost) return;
                int n = b.get() & 0xFF;
                for (int i = 0; i < n; i++) {
                    int id = b.getShort();
                    float x = b.getFloat(), y = b.getFloat(), z = b.getFloat();
                    float yaw = (b.get() & 0xFF) / 255f * 6.2832f;
                    float pitch = b.get() / 100f;
                    float spd = (b.get() & 0xFF) / 100f, cr = (b.get() & 0xFF) / 100f;
                    int wt = b.get() & 0xFF;
                    int hp = b.get();
                    int fl = b.get() & 0xFF;
                    gs.applyRemoteBot(id, x, y, z, yaw, pitch, spd, cr, wt & 15, wt >> 4, hp, (fl & 1) != 0,
                            (fl & 2) != 0, (fl >> 2) & 3, (fl >> 4) & 3);
                }
                break;
            }
            case T_WORLD: {
                if (isHost) return;
                gs.brAlive = b.getShort();
                teamScoreA = b.getShort(); teamScoreB = b.getShort();
                boolean hasBr = b.get() == 1;
                if (hasBr && gs.br != null) {
                    BattleRoyale br = gs.br;
                    BattleRoyale.Zone z = br.zone;
                    z.phase = b.get(); z.shrinking = b.get() == 1;
                    z.cx = b.getFloat(); z.cz = b.getFloat(); z.r = b.getFloat();
                    z.nx = b.getFloat(); z.nz = b.getFloat(); z.nr = b.getFloat();
                    z.timer = b.getFloat(); z.dps = b.getFloat();
                    float ax = b.getFloat(), az = b.getFloat(), bx = b.getFloat(), bz = b.getFloat(), t = b.getFloat();
                    br.syncPlane(ax, az, bx, bz, t);
                    int nd = b.get();
                    br.syncDrops(b, nd);
                }
                break;
            }
            case T_HIT: {
                int shooter = b.get();
                boolean onBot = b.get() == 1;
                int tid = b.getShort();
                float dmg = b.getFloat();
                boolean hs = b.get() == 1;
                int wpn = b.get();
                Peer sp = peer(shooter);
                String sname = sp != null ? sp.name : "Player";
                int steam = sp != null ? sp.team : 1;
                if (onBot) { if (isHost) gs.applyNetHitOnBot(tid, dmg, hs, sname, steam, shooter); }
                else if (tid == myId) gs.applyNetHitOnMe(dmg, hs, sname, steam, wpn);
                break;
            }
            case T_DMG: {
                int dmg = b.get() & 0xFF;
                boolean hs = b.get() == 1;
                String nm = getStr(b);
                gs.applyNetBotDamageOnMe(dmg, hs, nm);
                break;
            }
            case T_KILL: {
                if (!isHost) return;
                String k = getStr(b), v = getStr(b), how = getStr(b);
                int kt = b.get();
                applyKill(k, v, how, kt);
                gs.addLanFeed(k, v, how);
                relayFeed(k, v, how, -1);
                break;
            }
            case T_FEED: {
                if (isHost) return;
                String k = getStr(b), v = getStr(b), how = getStr(b);
                teamScoreA = b.getShort(); teamScoreB = b.getShort();
                gs.addLanFeed(k, v, how);
                break;
            }
            case T_OPEN: {
                if (isHost && gs.br != null) {
                    int idx = b.get();
                    if (idx >= 0 && idx < gs.br.drops.size()) gs.br.drops.get(idx).opened = true;
                }
                break;
            }
            case T_END: {
                int win = b.get();
                gs.onLanMatchEnd(win == myTeam);
                break;
            }
            case T_LEAVE: {
                int id = b.get();
                Peer p = peer(id);
                if (p != null) {
                    peers.remove(p);
                    gs.removeRemotePeer(id);
                    if (id == 0 && !isHost) { status = "Host closed the game"; active = false; }
                }
                break;
            }
        }
    }

    private int nextId() {
        for (int id = 1; id < MAX_PLAYERS; id++) if (peer(id) == null) return id;
        return MAX_PLAYERS - 1;
    }

    public String localIp() {
        try {
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            int ip = wm != null && wm.getConnectionInfo() != null ? wm.getConnectionInfo().getIpAddress() : 0;
            if (ip == 0) return "no Wi-Fi";
            return (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "." + ((ip >> 16) & 0xFF) + "." + ((ip >> 24) & 0xFF);
        } catch (Throwable t) { return "?"; }
    }

    public String teamName(int t) { return t == 0 ? "ALPHA" : "BRAVO"; }
}
