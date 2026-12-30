package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import static longlong.worksite.StarJournal.*;

/** Read-only plans come from the real crosshair. Start rechecks the live station and recipe. */
final class StarWorkPage {
    private static final Pattern SUPPLY_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private StarWorkPage() {}

    private static Component stack(ItemStack stack) {
        return stack.isEmpty() ? text("kiln.empty") : text("kiln.stack", stack.getCount(), stack.getHoverName());
    }

    static Component formula(StarMachine.Plan recipe) {
        return text("formula", stack(recipe.input()), recipe.output().getCount(), recipe.output().getHoverName(),
                recipe.ticks());
    }

    // The infuser describes its tank and at most one feed pair in the owner's language. Keep the
    // studio reading intact, translating only its registry names for the journal.
    static Component supply(String description) {
        var result = Component.empty();
        var ids = SUPPLY_ID.matcher(description);
        int start = 0;
        while (ids.find()) {
            var id = ResourceLocation.parse(ids.group());
            result.append(description.substring(start, ids.start()));
            result.append(BuiltInRegistries.ITEM.containsKey(id) ? item(ids.group())
                    : Component.translatable(id.toLanguageKey("chemical")));
            start = ids.end();
        }
        return result.append(description.substring(start));
    }

    private static String key(ServerPlayer p, BlockPos pos) {
        if (pos == null || !StarLab.reachable(p, pos)) return "aim";
        return Long.toString(pos.asLong()) + "/" + BuiltInRegistries.BLOCK.getKey(p.level().getBlockState(pos).getBlock());
    }

    static Component populate(ServerPlayer p, StarBook.Data d, List<Row> rows) {
        if (!StarLab.enabled(p)) {
            rows.add(new Row("off", text("work_off"), List.of(text("work_enable")), List.of(route("prefs", "@settings"))));
            return text("tab.work");
        }
        var s = StarLab.session(p);
        BlockPos pos = OrdinaryDeliveryApi.aimed(p);
        String key = key(p, pos);
        var tile = key.equals("aim") ? null : p.serverLevel().getBlockEntity(pos);
        var current = tile == null ? null : StarLab.read(p, pos);
        var seen = s.proof == null ? current : s.proof.last();
        var lines = new ArrayList<Component>();
        var actions = new ArrayList<Option>();
        lines.add(text("lab." + s.state));
        if (seen != null) {
            lines.add(text("gauge", item(seen.block()), text("side." + seen.front()), seen.progress(), seen.duration()));
            lines.add(text("kiln.slots", stack(seen.input()), stack(seen.output())));
            var station = s.proof == null ? tile : s.proof.tile;
            if (seen.version().startsWith("menu:")) {
                lines.add(text("kiln.burn", seen.energy()));
            } else if (station instanceof AbstractFurnaceBlockEntity kiln) {
                lines.add(text("kiln.fire", seen.energy(), stack(kiln.getItem(1))));
            } else {
                lines.add(text("kiln.power", seen.energy(), seen.perTick()));
                if (!seen.supply().isBlank()) lines.add(supply(seen.supply()));
            }
            if (seen.plan() != null) lines.add(formula(seen.plan()));
        } else if (s.altar != null || tile != null && RunicAltarApi.ALTAR.equals(
                BuiltInRegistries.BLOCK.getKey(tile.getBlockState().getBlock()).toString())) {
            var altar = s.altar != null ? s.altar.latest() : StarAltarMachine.aimed(p);
            if (altar.known()) {
                if (altar.inProgress()) {
                    lines.add(text("altar_energy", altar.usedEnergy(), altar.recipeEnergy()));
                    lines.add(text(s.altar == null ? "altar_join" : "altar_focus"));
                } else if (altar.outputStars() == 0) lines.add(text("altar_start"));
                lines.add(text("altar_output", altar.outputStars()));
            } else lines.add(text("altar_controller"));
        } else if (tile != null) {
            lines.add(text("menu", tile.getBlockState().getBlock().getName()));
        } else lines.add(text("aim"));
        if (s.busy()) actions.add(option("stop"));
        else if (tile != null) actions.add(option("watch"));
        actions.add(route("methods", "#notes"));
        actions.add(route("detail", "checkup"));
        rows.add(new Row("view:" + key, text("watch"), List.copyOf(lines), actions));
        if (!s.busy() && current != null) {
            long heat = tile instanceof AbstractFurnaceBlockEntity kiln ? StarCook.heat(kiln, current.energy()) : 0;
            for (var plan : StarLab.recipes(p, pos, p)) {
                var info = new ArrayList<Component>();
                info.add(formula(plan));
                var recipe = new ArrayList<Option>();
                if (tile instanceof AbstractFurnaceBlockEntity kiln) {
                    var lesson = d.lessons.get(StarLab.key(current.block(), plan.id()));
                    if (lesson != null)
                        info.add(text(lesson.signature().equals(StarProof.signature(p, plan, current.version()))
                                ? "reuse" : "new_recipe"));
                    var batch = StarCook.prepare(kiln, plan, p.getInventory().items, heat);
                    if (batch.problem().isEmpty()) {
                        info.add(text(batch.fuel().isEmpty() ? "cost" : "cost_fuel"));
                        recipe.add(confirm("run"));
                    } else {
                        if (!current.input().isEmpty()) info.add(text("kiln.loaded", stack(current.input())));
                        else if (batch.problem().equals("fuel"))
                            info.add(text("kiln.short", stack(kiln.getItem(1)), plan.ticks() - heat));
                        else info.add(text("lab." + batch.problem()));
                        recipe.add(option("watch"));
                    }
                } else {
                    info.add(text("manual"));
                    recipe.add(option("watch"));
                }
                rows.add(new Row("cook:" + key + "/" + StarProof.signature(p, plan, current.version()),
                        text("try", plan.output().getHoverName()), List.copyOf(info), recipe));
            }
        }
        var build = new ArrayList<Option>();
        var line = new ArrayList<Component>();
        line.add(text("line_how"));
        if (s.line != null && s.line.input() != null) {
            line.add(formula(s.line.input()));
            line.add(formula(s.line.output()));
            line.add(text("two", s.line.delivered()));
        }
        String next = s.line == null ? "first" : s.line.next();
        if (s.busy()) {
            line.add(text("lab." + s.state));
            build.add(option("stop"));
        } else if (!next.isEmpty()) {
            build.add(next.equals("start") ? confirm("start") : option(next));
            if (s.line != null) build.add(option("stop"));
        } else build.add(option("first"));
        rows.add(new Row("line:" + key, text("line"), List.copyOf(line), build));
        return text("tab.work");
    }

    static String act(ServerPlayer p, String row, String op) {
        var s = StarLab.session(p);
        if (op.equals("stop")) { s.stop(); return "stopped"; }
        if (!StarLab.enabled(p)) return "off";
        if (op.equals("start")) return s.line == null ? "stale" : s.line.start(p);
        var pos = OrdinaryDeliveryApi.aimed(p);
        String key = key(p, pos);
        if (pos == null || key.equals("aim")) return "aim";
        if (op.equals("watch") && (row.equals("view:" + key) || row.startsWith("cook:" + key + "/")))
            return StarLab.watch(p, pos);
        if (op.equals("run") && row.startsWith("cook:" + key + "/")) {
            var current = StarLab.read(p, pos);
            if (current != null) for (var plan : StarLab.recipes(p, pos, p)) {
                if (row.equals("cook:" + key + "/" + StarProof.signature(p, plan, current.version())))
                    return StarLab.run(p, p, pos, plan.id(), null);
            }
            return "stale";
        }
        if (row.equals("line:" + key)) return StarLine.mark(p, pos, op);
        return "stale";
    }
}
