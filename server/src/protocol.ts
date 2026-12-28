export interface SquadPacket {
  type: string;
  sender?: string;
  senderUuid?: string;
  ts: number;
  data?: Record<string, unknown>;
}

export interface MemberInfo {
  name: string;
  uuid: string;
}

export interface SocketAttachment {
  clientId: string;
  name: string;
  uuid: string;
  room: string;
  joinedAt: number;
  disconnected?: boolean;
}

export const CONTROL_PACKETS = {
  WELCOME: "WELCOME",
  MEMBER_JOIN: "MEMBER_JOIN",
  MEMBER_LEAVE: "MEMBER_LEAVE",
  ROOM_STATE_REQ: "ROOM_STATE_REQ",
  ROOM_STATE: "ROOM_STATE",
  PING: "PING",
  PONG: "PONG",
  ERROR: "ERROR",
} as const;

export const MAX_MESSAGE_BYTES = 16384;
export const MAX_ROOM_MEMBERS = 16;
export const MANUAL_ROOM_CODE_REGEX = /^[A-Za-z0-9]{4,8}$/;
export const PARTY_ROOM_ID_REGEX = /^party_[a-f0-9]{32}$/i;
export const CANONICAL_UUID_REGEX = /^[a-f0-9]{32}$/;
export const MAX_PLAYER_NAME_LENGTH = 32;
export const MAX_UUID_LENGTH = 64;

/**
 * Normalizes a manual room code (4-8 alphanumeric -> UPPERCASE) or an automatic
 * Hypixel party room ID (party_<32-hex-uuid> -> lowercase). Returns null if invalid.
 */
export function normalizeRoomId(raw: string): string | null {
  if (!raw) {
    return null;
  }
  const trimmed = raw.trim();
  if (PARTY_ROOM_ID_REGEX.test(trimmed)) {
    return trimmed.toLowerCase();
  }
  if (MANUAL_ROOM_CODE_REGEX.test(trimmed)) {
    return trimmed.toUpperCase();
  }
  return null;
}

/**
 * Normalizes Minecraft UUIDs (with or without dashes) into lowercase 32-char hex.
 * Non-UUID test identifiers are safely sanitized and preserved.
 */
export function normalizeUuid(raw: string | null): string {
  if (!raw) {
    return "";
  }
  const cleaned = raw.trim().replace(/[\r\n\t\0]/g, "");
  const deDashed = cleaned.replace(/-/g, "").toLowerCase();
  if (CANONICAL_UUID_REGEX.test(deDashed)) {
    return deDashed;
  }
  return cleaned.replace(/[^a-zA-Z0-9_-]/g, "").slice(0, MAX_UUID_LENGTH);
}
