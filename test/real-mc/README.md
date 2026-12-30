# Native Minecraft command-component regression

On Windows, the [isolated runner](../../qa/stall/README.md) assembles the classpath
and runs all the native checks here with the `native` scenario. Use `full` for
the separate, in-game save and reload check.

The journal's access and business tests also run in this lane. Building a
localized permissions row and restoring a saved dimension initialize Minecraft
components and resource identifiers. These require the full runtime classpath.

`WorkshopCommandCodecTest.java` deliberately stays out of the lightweight 17-input
`./check all` SDK lane. This test boots the actual Minecraft 1.21.1 component
codec, which needs the game runtime libraries (including Netty/Commons) and
vanilla assets; it does not start a game world or change its installation.

After building the Mod, construct a Java classpath containing the built Mod JAR,
the locked SDK inputs and nested numen_api JAR, the **same** Minecraft version's
runtime library JARs from the launcher version JSON, and the original client JAR
for vanilla assets (last, so the named SRG classes are used). With JDK 21, run:

```powershell
javac -proc:none -encoding UTF-8 -source 21 -target 21 -cp $mcClasspath -d build/real-mc-codec-test test/real-mc/WorkshopCommandCodecTest.java
java -ea -Xmx768m -cp ("build/real-mc-codec-test;" + $mcClasspath) longlong.worksite.WorkshopCommandCodecTest
```

The old unescaped `ResourceLocation` argument shape must fail the real codec;
the corrected command outputs must round-trip without losing translations or
changing primitive quantities. This supplements—not replaces—testing `/craftai
recipe` and `/craftai bag` in the real game.

## Stall trades

With the same classpath and Java flags, compile `ShopTradeTest.java` and run
`longlong.worksite.ShopTradeTest` with assertions enabled. It uses the actual
vanilla offer, discount and payment code, manually advances the offer's use
counter at the point where a villager would, and checks the shop ledger and
three desktop receipt frames. It does not fire a live NeoForge event.
