# Native Minecraft command-component regression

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
