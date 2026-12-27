# clientcommands for LiteLoader 1.12.2

Unofficial LiteLoader port of [Earthcomputer's clientcommands](https://github.com/Earthcomputer/clientcommands), with some features from newer versions rewritten for 1.12.2.
## Commands

See the [wiki](https://github.com/xqach/clientcommands-liteloader/wiki) for all commands.

`/chelp` lists them in game.

`/cabort /calias /cbook /ccalc /ccalcstack /ccrackrng /cenchant /cfind /cfindblock /cfinditem /cfish (WIP) /cgetdata /chelp /clook /cnote /cping /cpos /crelog /crender /creply /cshrug /csignsearch /cstartup /ctemprule /ctime /cweather`

Some of them give an advantage that servers may forbid. Check the rules first.

## Install

Put the `.litemod` from Releases into the `mods` folder of a 1.12.2 LiteLoader instance.

## Build

You need a Java 8 JDK.

    chmod +x gradlew
    JAVA_HOME=/usr/lib/jvm/java-8-openjdk ./gradlew build

The result is in `build/libs/`.

### If `dl.liteloader.com` returns error 500

The build uses a cached copy of the version list if the download fails. This gets one from BMCLAPI, a third-party mirror (use at your own discretion):

    DIR=~/.gradle/caches/minecraft/com/mumfrey/liteloader
    mkdir -p "$DIR"
    curl -fL https://bmclapi2.bangbang93.com/maven/com/mumfrey/liteloader/versions.json -o "$DIR/versions.json"

## License

MIT, see `LICENSE`. Original mod © 2019 Joseph Burton (Earthcomputer).
