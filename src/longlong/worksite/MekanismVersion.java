package longlong.worksite;

import java.lang.reflect.InvocationTargetException;
import longlong.learning.SkillCard;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** FML omits the distribution build numbers (.79 and .85). No ranges or filename inference. */
enum MekanismVersion {
    V14(SkillCard.MEKANISM_14, null),
    V19(SkillCard.MEKANISM_19, null),
    ABSENT(null, "mod_unavailable"),
    UNSUPPORTED(null, "version_unsupported"),
    UNREADABLE(null, "adapter_unavailable");

    final String environment;
    final String error;

    MekanismVersion(String environment, String error) {
        this.environment = environment;
        this.error = error;
    }

    boolean supported() { return error == null; }

    static MekanismVersion identify(String version) {
        return switch (version) {
            case "10.7.14" -> V14;
            case "10.7.19" -> V19;
            case null, default -> UNSUPPORTED;
        };
    }

    static MekanismVersion current() {
        try {
            var mods = ModList.get();
            if (mods == null) return ABSENT;
            var mod = mods.getModContainerById("mekanism");
            if (mod.isEmpty()) return ABSENT;
            // The minimal SDK classpath omits the Maven type returned by getVersion().
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.get().getModInfo());
            return identify(version == null ? null : version.toString());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (failure instanceof InvocationTargetException invocation && invocation.getCause() instanceof Error fatal
                    && !(fatal instanceof LinkageError)) throw fatal;
            return UNREADABLE;
        }
    }
}
