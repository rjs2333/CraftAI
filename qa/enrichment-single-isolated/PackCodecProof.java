import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.level.DataPackConfig;
import net.minecraft.world.level.WorldDataConfiguration;
import net.neoforged.fml.loading.LoadingModList;

/** Offline fixture generator against the locked .267 codec. Does not start a game or a runner. */
class PackCodecProof {
    static void emit(Path path, WorldDataConfiguration cfg, boolean expectedField) throws Exception {
        var data=(CompoundTag)WorldDataConfiguration.CODEC.encodeStart(NbtOps.INSTANCE,cfg).getOrThrow();
        if (data.contains("DataPacks")!=expectedField) throw new IllegalStateException("unexpected_codec_shape");
        var decoded=WorldDataConfiguration.CODEC.parse(NbtOps.INSTANCE,data).getOrThrow();
        if (!decoded.dataPacks().getEnabled().equals(cfg.dataPacks().getEnabled())
            || !decoded.dataPacks().getDisabled().equals(cfg.dataPacks().getDisabled()))
            throw new IllegalStateException("unexpected_codec_value");
        data.putString("LevelName","locator-single-isolated-3333333333333333");
        data.putInt("GameType",1);
        data.putBoolean("allowCommands",false);
        var generator=new CompoundTag();
        generator.putString("type","minecraft:flat");
        var overworld=new CompoundTag();
        overworld.put("generator",generator);
        var dimensions=new CompoundTag();
        dimensions.put("minecraft:overworld",overworld);
        var settings=new CompoundTag();
        settings.put("dimensions",dimensions);
        data.put("WorldGenSettings",settings);
        var root=new CompoundTag();
        root.put("Data",data);
        var temp=Files.createTempFile(path.getParent(),"world",".dat");
        NbtIo.writeCompressed(root,temp);
        Util.safeReplaceFile(path,temp,path.resolveSibling(path.getFileName()+".old"));
    }

    public static void main(String[] args) throws Exception {
        LoadingModList.of(List.of(),List.of(),List.of(),List.of(),Map.of());
        var dir=Path.of(args[0]);
        var cfg=WorldDataConfiguration.DEFAULT;
        emit(dir.resolve("omitted.dat"),cfg,false);
        emit(dir.resolve("explicit_vanilla.dat"),new WorldDataConfiguration(
            new DataPackConfig(List.of("vanilla"),List.of()),cfg.enabledFeatures()),true);
        emit(dir.resolve("explicit_override.dat"),new WorldDataConfiguration(
            new DataPackConfig(List.of("vanilla","file/craftai-blind-fixture-override"),List.of()),cfg.enabledFeatures()),true);
    }
}
