# ChunkProbe

Fabric client mod (Minecraft 1.21.11) that probes whether far-away chunks are loaded on a server
by sending out-of-range block actions and reading the block-update replies.

Only use on servers you own or have permission to test.

`/chunkprobe <chunkX> <chunkZ> [radius]` - probe chunks; `/chunkprobe stop` - cancel.

It does not make chunks render (the server only sends chunk data within its view distance).

Build: add a Gradle wrapper (`gradle wrapper`), then `./gradlew build`.
