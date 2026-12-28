import { DurableObject } from "cloudflare:workers";
import type { Env } from "./index";
import {
  CONTROL_PACKETS,
  MAX_MESSAGE_BYTES,
  MAX_PLAYER_NAME_LENGTH,
  MAX_ROOM_MEMBERS,
  normalizeRoomId,
  normalizeUuid,
  type MemberInfo,
  type SocketAttachment,
  type SquadPacket,
} from "./protocol";

const textEncoder = new TextEncoder();
const textDecoder = new TextDecoder();

function sanitizeString(value: string | null, maxLength: number): string {
  if (!value) {
    return "";
  }
  return value.trim().replace(/[\r\n\t\0]/g, "").slice(0, maxLength);
}

function randomShortId(): string {
  const bytes = new Uint8Array(4);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("").toUpperCase();
}

export class SquadRoom extends DurableObject<Env> {
  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    // Zero-compute edge keepalive for hibernating WebSockets.
    this.ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
  }

  async fetch(request: Request): Promise<Response> {
    const upgradeHeader = request.headers.get("Upgrade");
    if (!upgradeHeader || upgradeHeader.toLowerCase() !== "websocket") {
      return new Response(JSON.stringify({ error: "Expected Upgrade: websocket" }), {
        status: 426,
        headers: { "Content-Type": "application/json" },
      });
    }

    const url = new URL(request.url);
    const room = normalizeRoomId(url.searchParams.get("room") ?? "") ?? "UNKNOWN";
    const clientId = crypto.randomUUID();
    const rawName = sanitizeString(url.searchParams.get("player"), MAX_PLAYER_NAME_LENGTH);
    const name = rawName || `Player-${randomShortId().slice(0, 4)}`;
    const uuid = normalizeUuid(url.searchParams.get("uuid"));

    // Deduplicate reconnecting player with the same UUID or player name (case-insensitive).
    const existingSockets = this.ctx.getWebSockets();
    const replacedSockets = new Set<WebSocket>();
    const normalizedName = name.toLowerCase();

    for (const existing of existingSockets) {
      const meta = this.getAttachment(existing);
      if (!meta || meta.disconnected) {
        continue;
      }
      const sameUuid = uuid.length > 0 && meta.uuid.length > 0 && meta.uuid === uuid;
      const sameName = meta.name.toLowerCase() === normalizedName;
      if (sameUuid || sameName) {
        replacedSockets.add(existing);
        this.markDisconnected(existing, meta);
        try {
          existing.close(1000, "Replaced by newer connection");
        } catch {
          // Ignore already-closed sockets.
        }
      }
    }

    // Count active members excluding replaced sockets.
    let activeCount = 0;
    for (const existing of existingSockets) {
      if (replacedSockets.has(existing)) {
        continue;
      }
      const meta = this.getAttachment(existing);
      if (meta && !meta.disconnected) {
        activeCount++;
      }
    }

    if (activeCount >= MAX_ROOM_MEMBERS) {
      return new Response(JSON.stringify({ error: "Room is full" }), {
        status: 429,
        headers: { "Content-Type": "application/json" },
      });
    }

    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);

    this.ctx.acceptWebSocket(server);
    const attachment: SocketAttachment = {
      clientId,
      name,
      uuid,
      room,
      joinedAt: Date.now(),
    };
    server.serializeAttachment(attachment);

    const now = Date.now();
    const members = this.getMembers();
    const uuids = this.getMemberUuids(members);

    const welcomePacket: SquadPacket = {
      type: CONTROL_PACKETS.WELCOME,
      ts: now,
      data: {
        room,
        clientId,
        members,
        uuids,
      },
    };
    this.safeSend(server, JSON.stringify(welcomePacket));

    const joinPacket: SquadPacket = {
      type: CONTROL_PACKETS.MEMBER_JOIN,
      sender: name,
      senderUuid: uuid,
      ts: now,
      data: {
        name,
        uuid,
        members,
        uuids,
      },
    };
    this.broadcast(server, JSON.stringify(joinPacket));

    const roomStatePacket: SquadPacket = {
      type: CONTROL_PACKETS.ROOM_STATE,
      ts: now,
      data: {
        room,
        members,
        uuids,
      },
    };
    this.broadcastAll(JSON.stringify(roomStatePacket));

    return new Response(null, {
      status: 101,
      webSocket: client,
    });
  }

  async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
    const meta = this.getAttachment(ws);
    if (!meta || meta.disconnected) {
      return;
    }

    const rawText = typeof message === "string" ? message : textDecoder.decode(message);
    const byteLength =
      typeof message === "string" ? textEncoder.encode(message).byteLength : message.byteLength;

    if (byteLength > MAX_MESSAGE_BYTES) {
      this.sendError(ws, "PAYLOAD_TOO_LARGE", `Message exceeds ${MAX_MESSAGE_BYTES} bytes`);
      return;
    }

    let parsed: unknown;
    try {
      parsed = JSON.parse(rawText);
    } catch {
      this.sendError(ws, "INVALID_JSON", "Message must be valid JSON");
      return;
    }

    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      this.sendError(ws, "INVALID_PACKET", "Packet must be a JSON object");
      return;
    }

    const incoming = parsed as Partial<SquadPacket>;
    if (typeof incoming.type !== "string" || incoming.type.trim().length === 0) {
      this.sendError(ws, "MISSING_TYPE", "Packet type must be a non-empty string");
      return;
    }

    const type = incoming.type.trim().toUpperCase();
    const now = Date.now();

    if (type === CONTROL_PACKETS.PING) {
      const incomingData =
        incoming.data && typeof incoming.data === "object" && !Array.isArray(incoming.data)
          ? incoming.data
          : undefined;
      const clientTime =
        incomingData && typeof incomingData.clientTime === "number"
          ? incomingData.clientTime
          : typeof incoming.ts === "number"
            ? incoming.ts
            : now;

      const pongPacket: SquadPacket = {
        type: CONTROL_PACKETS.PONG,
        ts: now,
        data: {
          clientTime,
          serverTime: now,
        },
      };
      this.safeSend(ws, JSON.stringify(pongPacket));
      return;
    }

    if (type === CONTROL_PACKETS.ROOM_STATE_REQ) {
      const members = this.getMembers();
      const statePacket: SquadPacket = {
        type: CONTROL_PACKETS.ROOM_STATE,
        ts: now,
        data: {
          room: meta.room,
          members,
          uuids: this.getMemberUuids(members),
        },
      };
      this.safeSend(ws, JSON.stringify(statePacket));
      return;
    }

    // Relay all application packets (e.g. TEST_MESSAGE, future PLAYER_POS, CHEST_UPDATE)
    // to every other connected client in this room without echoing back to sender.
    const outgoing: SquadPacket = {
      type,
      sender: meta.name,
      senderUuid: meta.uuid,
      ts: typeof incoming.ts === "number" ? incoming.ts : now,
    };

    if (incoming.data && typeof incoming.data === "object" && !Array.isArray(incoming.data)) {
      outgoing.data = incoming.data;
    }

    this.broadcast(ws, JSON.stringify(outgoing));
  }

  async webSocketClose(ws: WebSocket, code: number, _reason: string, _wasClean: boolean): Promise<void> {
    this.handleDisconnect(ws, code);
  }

  async webSocketError(ws: WebSocket, _error: unknown): Promise<void> {
    this.handleDisconnect(ws, 1011);
  }

  private handleDisconnect(ws: WebSocket, code: number): void {
    const meta = this.getAttachment(ws);
    if (!meta || meta.disconnected) {
      return;
    }

    this.markDisconnected(ws, meta);

    // Exclude ws explicitly because ctx.getWebSockets() may still contain it during close.
    const now = Date.now();
    const members = this.getMembers(ws);
    const uuids = this.getMemberUuids(members);

    const leavePacket: SquadPacket = {
      type: CONTROL_PACKETS.MEMBER_LEAVE,
      sender: meta.name,
      senderUuid: meta.uuid,
      ts: now,
      data: {
        name: meta.name,
        uuid: meta.uuid,
        members,
        uuids,
      },
    };
    this.broadcast(ws, JSON.stringify(leavePacket));

    const roomStatePacket: SquadPacket = {
      type: CONTROL_PACKETS.ROOM_STATE,
      ts: now,
      data: {
        room: meta.room,
        members,
        uuids,
      },
    };
    this.broadcast(ws, JSON.stringify(roomStatePacket));

    try {
      const closeCode = code >= 1000 && code <= 4999 && code !== 1005 && code !== 1006 ? code : 1000;
      ws.close(closeCode, "Closed");
    } catch {
      // Ignore already-closed sockets.
    }
  }

  private getMembers(exclude?: WebSocket): MemberInfo[] {
    const members: MemberInfo[] = [];
    for (const socket of this.ctx.getWebSockets()) {
      if (socket === exclude) {
        continue;
      }
      const meta = this.getAttachment(socket);
      if (!meta || meta.disconnected) {
        continue;
      }
      members.push({
        name: meta.name,
        uuid: meta.uuid,
      });
    }
    return members;
  }

  private getMemberUuids(members: MemberInfo[]): string[] {
    const seen = new Set<string>();
    const uuids: string[] = [];
    for (const member of members) {
      if (member.uuid && !seen.has(member.uuid)) {
        seen.add(member.uuid);
        uuids.push(member.uuid);
      }
    }
    return uuids;
  }

  private broadcastAll(payload: string, exclude?: WebSocket): void {
    for (const socket of this.ctx.getWebSockets()) {
      if (exclude && socket === exclude) {
        continue;
      }
      const meta = this.getAttachment(socket);
      if (meta?.disconnected) {
        continue;
      }
      this.safeSend(socket, payload);
    }
  }

  private broadcast(exclude: WebSocket, payload: string): void {
    this.broadcastAll(payload, exclude);
  }

  private safeSend(socket: WebSocket, payload: string): void {
    try {
      socket.send(payload);
    } catch {
      const meta = this.getAttachment(socket);
      if (meta && !meta.disconnected) {
        this.markDisconnected(socket, meta);
      }
      try {
        socket.close(1011, "Send failed");
      } catch {
        // Ignore already-closed sockets.
      }
    }
  }

  private sendError(ws: WebSocket, code: string, message: string): void {
    const errorPacket: SquadPacket = {
      type: CONTROL_PACKETS.ERROR,
      ts: Date.now(),
      data: { code, message },
    };
    this.safeSend(ws, JSON.stringify(errorPacket));
  }

  private getAttachment(ws: WebSocket): SocketAttachment | null {
    try {
      return (ws.deserializeAttachment() as SocketAttachment | null) ?? null;
    } catch {
      return null;
    }
  }

  private markDisconnected(ws: WebSocket, meta: SocketAttachment): void {
    try {
      ws.serializeAttachment({ ...meta, disconnected: true });
    } catch {
      // Ignore if socket can no longer update attachment.
    }
  }
}
