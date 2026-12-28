import { normalizeRoomId } from "./protocol";
import { SquadRoom } from "./room";

export { SquadRoom };

export interface Env {
  SQUAD_ROOM: DurableObjectNamespace<SquadRoom>;
}

const JSON_HEADERS = {
  "Content-Type": "application/json",
};

export default {
  async fetch(request: Request, env: Env, _ctx: ExecutionContext): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/health" && request.method === "GET") {
      return new Response(
        JSON.stringify({
          ok: true,
          service: "squad-sync-relay",
          version: "1.1.0",
        }),
        { status: 200, headers: JSON_HEADERS },
      );
    }

    const roomPrefix = "/room/";
    if (url.pathname.startsWith(roomPrefix)) {
      const rawCode = decodeURIComponent(url.pathname.slice(roomPrefix.length));
      const roomId = normalizeRoomId(rawCode);

      if (!roomId) {
        return new Response(
          JSON.stringify({
            error: "Invalid room ID. Use a 4-8 character room code or party_<32-char-uuid>.",
          }),
          { status: 400, headers: JSON_HEADERS },
        );
      }

      const upgradeHeader = request.headers.get("Upgrade");
      if (!upgradeHeader || upgradeHeader.toLowerCase() !== "websocket") {
        return new Response(JSON.stringify({ error: "Expected Upgrade: websocket" }), {
          status: 426,
          headers: JSON_HEADERS,
        });
      }

      const forwardedUrl = new URL(request.url);
      forwardedUrl.searchParams.set("room", roomId);
      const forwardedRequest = new Request(forwardedUrl.toString(), request);

      const id = env.SQUAD_ROOM.idFromName(roomId);
      const stub = env.SQUAD_ROOM.get(id);
      return stub.fetch(forwardedRequest);
    }

    return new Response(JSON.stringify({ error: "Not found" }), {
      status: 404,
      headers: JSON_HEADERS,
    });
  },
};
