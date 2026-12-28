import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { fileURLToPath } from "node:url";
import path from "node:path";

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const SERVER_DIR = path.resolve(__dirname, "..");

const PORT = 8787;
const HOST = "127.0.0.1";
const BASE_HTTP = `http://${HOST}:${PORT}`;
const BASE_WS = `ws://${HOST}:${PORT}`;

class TestClient {
  constructor(name, room, uuid) {
    this.name = name;
    this.room = room;
    this.uuid = uuid;
    this.messages = [];
    this.waiters = [];
    this.ws = null;
  }

  async connect() {
    const url = `${BASE_WS}/room/${encodeURIComponent(this.room)}?player=${encodeURIComponent(this.name)}&uuid=${encodeURIComponent(this.uuid)}`;
    await new Promise((resolve, reject) => {
      const ws = new WebSocket(url);
      this.ws = ws;

      const timer = setTimeout(() => {
        reject(new Error(`${this.name}: Timed out opening WebSocket`));
      }, 10000);

      ws.addEventListener("open", () => {
        clearTimeout(timer);
        resolve();
      });

      ws.addEventListener("error", (err) => {
        clearTimeout(timer);
        reject(new Error(`${this.name}: WebSocket error: ${err?.message ?? "unknown"}`));
      });

      ws.addEventListener("message", (event) => {
        const raw = typeof event.data === "string" ? event.data : String(event.data);
        let entry = { raw, json: null };
        try {
          entry.json = JSON.parse(raw);
        } catch {
          // Non-JSON message (e.g. raw "pong")
        }
        this.messages.push(entry);

        const remaining = [];
        for (const waiter of this.waiters) {
          if (waiter.predicate(entry)) {
            clearTimeout(waiter.timer);
            waiter.resolve(entry);
          } else {
            remaining.push(waiter);
          }
        }
        this.waiters = remaining;
      });
    });
  }

  waitFor(predicate, label, timeoutMs = 5000) {
    const existingIdx = this.messages.findIndex(predicate);
    if (existingIdx !== -1) {
      return Promise.resolve(this.messages[existingIdx]);
    }
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.waiters = this.waiters.filter((w) => w.timer !== timer);
        reject(new Error(`${this.name}: Timed out waiting for ${label}. Received: ${JSON.stringify(this.messages.map((m) => m.raw))}`));
      }, timeoutMs);
      this.waiters.push({ predicate, resolve, timer });
    });
  }

  clearMessages() {
    this.messages = [];
  }

  sendJson(obj) {
    this.ws.send(JSON.stringify(obj));
  }

  sendRaw(str) {
    this.ws.send(str);
  }

  async close() {
    if (!this.ws || this.ws.readyState === WebSocket.CLOSED) {
      return;
    }
    await new Promise((resolve) => {
      const timer = setTimeout(resolve, 2000);
      this.ws.addEventListener("close", () => {
        clearTimeout(timer);
        resolve();
      });
      this.ws.close(1000, "test done");
    });
  }
}

async function waitForHealth(timeoutMs = 30000) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    try {
      const res = await fetch(`${BASE_HTTP}/health`);
      if (res.ok) {
        return;
      }
    } catch {
      // Server not ready yet
    }
    await new Promise((r) => setTimeout(r, 400));
  }
  throw new Error("Timed out waiting for wrangler dev /health endpoint");
}

function killProcessTree(proc) {
  if (!proc || proc.exitCode !== null) {
    return;
  }
  if (process.platform === "win32") {
    spawn("taskkill", ["/PID", String(proc.pid), "/T", "/F"], { stdio: "ignore" });
  } else {
    proc.kill("SIGTERM");
  }
}

async function run() {
  console.log("Starting local wrangler dev server...");
  const isWin = process.platform === "win32";
  const wranglerCmd = isWin ? "cmd.exe" : "npx";
  const wranglerArgs = isWin
    ? ["/c", "npx", "wrangler", "dev", "--port", String(PORT), "--ip", HOST]
    : ["wrangler", "dev", "--port", String(PORT), "--ip", HOST];

  const proc = spawn(wranglerCmd, wranglerArgs, {
    cwd: SERVER_DIR,
    stdio: ["ignore", "pipe", "pipe"],
  });

  let logs = "";
  proc.stdout.on("data", (d) => {
    logs += d.toString();
  });
  proc.stderr.on("data", (d) => {
    logs += d.toString();
  });

  const alice = new TestClient("Alice", "TEST1", "uuid-alice");
  const bob = new TestClient("Bob", "TEST1", "uuid-bob");
  const charlie = new TestClient("Charlie", "OTHER", "uuid-charlie");

  const PARTY_LEADER_UUID = "069a79f444e94726a5befca90e38aaf5";
  const PARTY_LEADER_DASHED = "069a79f4-44e9-4726-a5be-fca90e38aaf5";
  const PARTY_MEMBER_UUID = "853c80ef3c3749fdaa49938b674adae6";
  const PARTY_ROOM_ID = `party_${PARTY_LEADER_UUID}`;
  const partyLeader = new TestClient("Leader", PARTY_ROOM_ID, PARTY_LEADER_DASHED);
  const partyMember = new TestClient("Member", PARTY_ROOM_ID.toUpperCase(), PARTY_MEMBER_UUID);

  try {
    await waitForHealth(30000);
    console.log("✓ Server is up");

    // 1. Health check
    const healthRes = await fetch(`${BASE_HTTP}/health`);
    assert.equal(healthRes.status, 200);
    const healthJson = await healthRes.json();
    assert.equal(healthJson.ok, true);
    console.log("✓ 1. GET /health returns { ok: true }");

    // 2. Invalid room code
    const badRoomRes = await fetch(`${BASE_HTTP}/room/!`);
    assert.equal(badRoomRes.status, 400);
    const badPartyRes = await fetch(`${BASE_HTTP}/room/party_short`);
    assert.equal(badPartyRes.status, 400);
    console.log("✓ 2. Invalid room code and malformed party ID return 400");

    // 3. Alice joins TEST1
    await alice.connect();
    const aliceWelcome = await alice.waitFor((m) => m.json?.type === "WELCOME", "WELCOME");
    assert.equal(aliceWelcome.json.data.room, "TEST1");
    assert.equal(aliceWelcome.json.data.members.length, 1);
    assert.equal(aliceWelcome.json.data.members[0].name, "Alice");
    console.log("✓ 3. Alice joined TEST1 and received WELCOME");

    // 4. Bob joins TEST1
    await bob.connect();
    const bobWelcome = await bob.waitFor((m) => m.json?.type === "WELCOME", "WELCOME");
    assert.equal(bobWelcome.json.data.room, "TEST1");
    const bobMemberNames = bobWelcome.json.data.members.map((m) => m.name).sort();
    assert.deepEqual(bobMemberNames, ["Alice", "Bob"]);

    const aliceSawBob = await alice.waitFor(
      (m) => m.json?.type === "MEMBER_JOIN" && m.json?.data?.name === "Bob",
      "MEMBER_JOIN for Bob",
    );
    assert.equal(aliceSawBob.json.data.members.length, 2);
    console.log("✓ 4. Bob joined TEST1; Alice received MEMBER_JOIN");

    // 5. Charlie joins OTHER
    await charlie.connect();
    const charlieWelcome = await charlie.waitFor((m) => m.json?.type === "WELCOME", "WELCOME");
    assert.equal(charlieWelcome.json.data.room, "OTHER");
    assert.deepEqual(
      charlieWelcome.json.data.members.map((m) => m.name),
      ["Charlie"],
    );
    console.log("✓ 5. Charlie joined isolated room OTHER");

    // 6. Broadcast TEST_MESSAGE (no echo to sender, no leak to OTHER room)
    alice.clearMessages();
    bob.clearMessages();
    charlie.clearMessages();

    alice.sendJson({
      type: "TEST_MESSAGE",
      ts: Date.now(),
      data: { message: "Hello Bedwars!" },
    });

    const bobMsg = await bob.waitFor((m) => m.json?.type === "TEST_MESSAGE", "TEST_MESSAGE");
    assert.equal(bobMsg.json.sender, "Alice");
    assert.equal(bobMsg.json.data.message, "Hello Bedwars!");

    await new Promise((r) => setTimeout(r, 300));
    assert.equal(
      alice.messages.some((m) => m.json?.type === "TEST_MESSAGE"),
      false,
      "Alice must NOT receive her own broadcast",
    );
    assert.equal(
      charlie.messages.some((m) => m.json?.type === "TEST_MESSAGE"),
      false,
      "Charlie in room OTHER must NOT receive TEST1 broadcast",
    );
    console.log("✓ 6. TEST_MESSAGE broadcast delivered only to Bob (no echo, no cross-room leak)");

    // 7. JSON PING -> PONG (only to sender)
    alice.clearMessages();
    bob.clearMessages();
    alice.sendJson({ type: "PING", ts: Date.now(), data: { clientTime: 12345 } });
    const pong = await alice.waitFor((m) => m.json?.type === "PONG", "PONG");
    assert.equal(pong.json.data.clientTime, 12345);
    assert.equal(typeof pong.json.data.serverTime, "number");

    await new Promise((r) => setTimeout(r, 200));
    assert.equal(
      bob.messages.some((m) => m.json?.type === "PONG"),
      false,
      "Bob must NOT receive Alice's PONG",
    );
    console.log("✓ 7. PING returned PONG only to sender");

    // 8. Raw WebSocket auto-response ping -> pong
    alice.clearMessages();
    alice.sendRaw("ping");
    await alice.waitFor((m) => m.raw === "pong", 'raw "pong"');
    console.log('✓ 8. Raw "ping" received auto-response "pong"');

    // 9. Bob disconnects -> Alice receives MEMBER_LEAVE and ROOM_STATE
    alice.clearMessages();
    await bob.close();
    const leaveMsg = await alice.waitFor(
      (m) => m.json?.type === "MEMBER_LEAVE" && m.json?.data?.name === "Bob",
      "MEMBER_LEAVE for Bob",
    );
    assert.deepEqual(
      leaveMsg.json.data.members.map((m) => m.name),
      ["Alice"],
    );
    const aliceLeaveState = await alice.waitFor(
      (m) => m.json?.type === "ROOM_STATE" && m.json?.data?.members?.length === 1,
      "ROOM_STATE after Bob left",
    );
    assert.deepEqual(aliceLeaveState.json.data.uuids, ["uuid-alice"]);
    console.log("✓ 9. Bob disconnected; Alice received MEMBER_LEAVE and ROOM_STATE with [Alice]");

    // 10. Party room ID preserved intact (not truncated to 8 chars) & UUID canonicalized
    await partyLeader.connect();
    const leaderWelcome = await partyLeader.waitFor((m) => m.json?.type === "WELCOME", "party WELCOME");
    assert.equal(leaderWelcome.json.data.room, PARTY_ROOM_ID);
    assert.deepEqual(leaderWelcome.json.data.uuids, [PARTY_LEADER_UUID]);
    const leaderState1 = await partyLeader.waitFor(
      (m) => m.json?.type === "ROOM_STATE",
      "party ROOM_STATE on leader join",
    );
    assert.equal(leaderState1.json.data.room, PARTY_ROOM_ID);
    assert.deepEqual(leaderState1.json.data.uuids, [PARTY_LEADER_UUID]);
    console.log("✓ 10. Party room ID preserved & dashed UUID canonicalized in WELCOME + ROOM_STATE");

    // 11. Second member joins (with uppercase party room ID) -> ROOM_STATE broadcast to both
    partyLeader.clearMessages();
    await partyMember.connect();
    const leaderState2 = await partyLeader.waitFor(
      (m) => m.json?.type === "ROOM_STATE" && m.json?.data?.uuids?.length === 2,
      "party ROOM_STATE with 2 UUIDs",
    );
    const memberState2 = await partyMember.waitFor(
      (m) => m.json?.type === "ROOM_STATE" && m.json?.data?.uuids?.length === 2,
      "member ROOM_STATE with 2 UUIDs",
    );
    assert.deepEqual([...leaderState2.json.data.uuids].sort(), [PARTY_LEADER_UUID, PARTY_MEMBER_UUID].sort());
    assert.deepEqual([...memberState2.json.data.uuids].sort(), [PARTY_LEADER_UUID, PARTY_MEMBER_UUID].sort());
    console.log("✓ 11. ROOM_STATE broadcast delivered to all party members with both canonical UUIDs");

    // 12. Member leaves -> leader immediately receives ROOM_STATE with only leader UUID
    partyLeader.clearMessages();
    await partyMember.close();
    const leaderState3 = await partyLeader.waitFor(
      (m) => m.json?.type === "ROOM_STATE" && m.json?.data?.uuids?.length === 1,
      "party ROOM_STATE after member left",
    );
    assert.deepEqual(leaderState3.json.data.uuids, [PARTY_LEADER_UUID]);
    console.log("✓ 12. ROOM_STATE broadcast updated leader immediately on member leave");

    console.log("\nALL 12 TESTS PASSED!");
  } catch (err) {
    console.error("\nTEST FAILED:", err);
    if (logs) {
      console.error("\n--- wrangler dev logs ---\n" + logs.slice(-4000));
    }
    process.exitCode = 1;
  } finally {
    await Promise.allSettled([
      alice.close(),
      bob.close(),
      charlie.close(),
      partyLeader.close(),
      partyMember.close(),
    ]);
    killProcessTree(proc);
  }
}

await run();
