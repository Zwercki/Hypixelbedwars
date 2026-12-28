# Hypixel Bedwars Squad-Sync (Phase 1)

Monorepo für die Echtzeit-Squad-Kommunikation in Minecraft 1.8.9 (Forge):

- **`/server`** – Cloudflare Worker + SQLite-backed Durable Objects (WebSocket Hibernation API, 100 % kostenlos, In-Memory-State über Socket-Attachments).
- **`/mod`** – Minecraft 1.8.9 Forge Client-Mod (Essential Loom + Shadow Fat-JAR mit `Java-WebSocket` & `SLF4J`).

## Lokaler Server-Test

```powershell
cd server
npm install
npm run typecheck
npm test
```

## Mod bauen

```powershell
cd mod
.\gradlew.bat build
```

Die fertige Fat-JAR liegt anschließend unter `mod/build/libs/squadsync-1.0.0.jar`.

## In-Game-Befehle (Client-Side)

- `/squad create` – Erstellt einen neuen Raum und zeigt einen klickbaren Code zum Kopieren an.
- `/squad join <code>` – Verbindet dich mit dem Raum deiner Freunde.
- `/squad leave` – Trennt die Verbindung.
- `/squad status` – Zeigt Verbindungsstatus, Raum-Code und verbundene Mitspieler.
- `/squad ping` – Misst die echte Roundtrip-Latenz zum Server (ms).
- `/squad test <nachricht>` – Sendet eine Testnachricht an alle anderen im Raum.
