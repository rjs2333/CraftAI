package longlong.worksite;

import java.util.List;
import java.util.regex.Pattern;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/** One read for the owner already selected by DesktopScopeApi.activity. No messages, screens or saved grants. */
final class DeskAdvice {
    static final int LIMIT = 230;
    private static final Pattern UUID = Pattern.compile("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}");
    private static final String CHECK = "在游戏里复查：/ourscraft checkup detail";
    private static final String COACH = "在游戏里看路线：/ourscraft coach";

    private DeskAdvice() {}

    /** Empty rejects malformed topics before the bridge can echo them in its receipt. */
    static String read(ServerPlayer owner, String topic) {
        if (topic == null || topic.length() > 109) return "";
        var query = DeskAdvicePantry.Query.parse(topic);
        if (query == null && !topic.equals("machine") && !topic.equals("coach") && !topic.equals("leftovers"))
            return "";
        try {
            if (owner == null || !owner.serverLevel().getServer().isSameThread()
                    || !WorkshopConfig.enabled(Feature.COOPERATION))
                return "没连上本地单人档的主人，请在游戏里确认桌宠协作。";
            return switch (topic) {
                case "machine" -> machine(owner);
                case "coach" -> coach(owner);
                default -> DeskAdvicePantry.read(owner, query);
            };
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Checkup.propagate(failure);
            return switch (topic) {
                case "machine" -> "这次没读到机器状态。" + CHECK;
                case "coach" -> "这次没能核实任务和进度。" + COACH;
                default -> "这次没能核实本档配方，请回游戏用 /ourscraft pantry 再查。";
            };
        }
    }

    // Only registry identifiers go into game links. Labels, lore and arbitrary rich text never cross the bridge.
    static boolean publicId(String id) {
        return Policy.registryId(id) && !UUID.matcher(id).find()
                && !id.contains(":/") && !id.contains("//") && !id.endsWith("/") && !id.contains("..");
    }

    private static String machine(ServerPlayer owner) throws ReflectiveOperationException {
        if (!Checkup.allowed(owner))
            return "体检要由本地单人档的主人发起。请在游戏里确认没有旁观，并开启机器、库存和配方查询。";
        var site = Checkup.sight(owner);
        if (site == null) return "准星下没看到够得着的机器。请靠近、移开遮挡，再对准机器。" + CHECK;
        var reading = CheckupMachine.read(owner, site);
        if (reading == null)
            return "这台设备不支持体检，或你没有读取权限。请对准未上锁的原版炉或有权查看的富集室。" + CHECK;
        return diagnosis(site.block(), reading);
    }

    static String diagnosis(String block, CheckupMachine.Reading reading) {
        String device = switch (block) {
            case "minecraft:furnace" -> "熔炉";
            case "minecraft:blast_furnace" -> "高炉";
            case "minecraft:smoker" -> "烟熏炉";
            case "mekanism:enrichment_chamber" -> "富集室";
            default -> throw new IllegalArgumentException("unsupported machine");
        };
        String result = switch (reading.result()) {
            case "input" -> "进料槽是空的，先放原料。";
            case "output" -> "出料口放不下这一批，先取走成品或异物。";
            case "fuel" -> "余火耗尽了，也没有可用燃料，先补燃料。";
            case "energy" -> "储能不够下一刻使用，先检查供电。";
            case "ready" -> "暂时没看到进出料或供能受阻，是否持续运转还得再看。";
            default -> "配方或读数还不能确认，暂时判断不了卡在哪。";
        };
        return "准星下的" + device + "：" + result + CHECK;
    }

    private static String coach(ServerPlayer owner) throws ReflectiveOperationException {
        if (!ShopCounter.authorized(owner))
            return "请在本地单人档用主人角色退出旁观，确认库存查询和学习已开启。" + COACH;
        boolean ftb = ModList.get().isLoaded("ftbquests");
        return route(ftb, PackCoach.read(owner, ftb));
    }

    static String route(boolean ftb, List<PackCoach.Route> routes) {
        if (routes == null) return "当前 FTB 任务书版本不支持核对路线。" + COACH;
        if (routes.isEmpty()) return (ftb ? "FTB 任务书里" : "本档原版进度里")
                + "暂时没找到能确认的下一步。" + COACH;
        var route = routes.getFirst();
        String id = route.id().toString();
        if (!publicId(id)) return "路线编号不适合在私聊里显示。" + COACH;
        String step;
        if (ftb && id.matches("ftbquests:[0-9a-f]{1,16}")) step = "FTB 任务书：队伍可以开始这一步。";
        else if (!ftb && id.startsWith("minecraft:")) step = "原版进度页：上一级已完成，这一步还没完成。";
        else if (!ftb && id.equals("ourscraft:kit/crafting_table"))
            step = "本档配方 minecraft:crafting_table：把木板摆满随身的 2×2 合成格。";
        else if (!ftb && id.equals("ourscraft:kit/furnace"))
            step = "本档配方 minecraft:furnace：在工作台上摆满外圈，中间留空。";
        else return "这次没能核实路线来源。" + COACH;
        if (route.gap() == 0) step += "这一项的背包材料够了。";
        if (route.gap() > 0) step += "按你的背包算，这一项还缺 " + route.gap() + " 件。";
        return step + COACH + " " + id;
    }
}
