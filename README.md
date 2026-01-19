# MinechatSync (Paper)

Global chat bridge between a Minecraft Paper server and a Minechat Socket.IO backend.

## Build / Which JAR to use
This project produces **two** JARs:

- `build/libs/MinechatSync-1.0.jar` → **use this one** (fat/shaded jar, includes Socket.IO client deps)
- `build/libs/MinechatSync-1.0-dev.jar` → dev/thin jar (does NOT include dependencies, will crash on server)

If you see:

`java.lang.NoClassDefFoundError: io/socket/client/IO$Options`

it means you accidentally deployed the **thin** jar.

## Config
After first boot, `plugins/MinechatSync/config.yml` will be created.

Key settings:

- `socket.endpoint`: e.g. `http://localhost:3000`
- `socket.path`: must match backend `mcSocket.js` path (default `/mc`)

## Backend events
- Minecraft -> Minechat: `mc.global.message`
- Minechat -> Minecraft: `minechat.global.message`

## Notes
- This plugin sends **plain text** chat (no colors/formatting).
- `identity.serverId` is auto-generated to help avoid echo loops if backend includes `originId`.
