package longlong.worksite;

/** Factory rounds and personal milestones. FTB quest IDs refer to the two distinct ATM10 routes. */
final class StarIndustry {
    private StarIndustry() {}

    static void factory(StarDeck.Builder b) {
        b.add("restock", true, "inventory",
                "factory/stock");
        b.add("rush", false, "inventory furnace",
                "factory/sprint");
        b.add("jam", true, "inventory furnace",
                "factory/jam");
        b.add("power", false, "inventory mekanism station/mekanism:enrichment_chamber",
                "factory/power");
        b.add("energy", true, "inventory mekanism station/mekanism:enrichment_chamber",
                "factory/energy");
        b.add("maker", true, "inventory table",
                "craft/minecraft:furnace station/minecraft:furnace smelt/minecraft:stone");
        b.add("night", false, "inventory furnace",
                "factory/stock factory/sprint photo");
        b.add("rescue", false, "inventory furnace",
                "factory/jam factory/sprint");
        b.add("breakfast", true, "inventory machines station/minecraft:smoker",
                "machine/minecraft:smoker eat");
        b.add("reserve", true, "inventory machines furnace",
                "machine/minecraft:furnace factory/stock");
        b.add("ore", false, "inventory machines station/minecraft:blast_furnace",
                "machine/minecraft:blast_furnace craft/minecraft:bucket");
        b.add("line", false, "inventory machines furnace iron",
                "line");
        b.add("catch", false, "inventory machines furnace iron",
                "blocked line");
        b.add("two", false, "inventory machines furnace",
                "machine/minecraft:furnace master/minecraft:furnace");
        b.add("infuse", false, "inventory infuser station/mekanism:metallurgic_infuser",
                "machine/mekanism:metallurgic_infuser");
        b.add("recover", false, "inventory mekanism station/mekanism:enrichment_chamber",
                "factory/power factory/energy");
    }

    static void cross(StarDeck.Builder b) {
        b.add("wood", true, "inventory !table no_quests|quest/5CF320E9C4C1B1E1",
                "hold/#minecraft:logs");
        b.add("table", true, "inventory wood !table no_quests|quest/282CE3A088AE5CFB",
                "craft/minecraft:crafting_table");
        b.add("lights", true, "table",
                "craft/minecraft:torch station/minecraft:torch");
        b.add("ferry", false, "inventory wood|table",
                "boat return");
        b.add("raw", false, "inventory raw iron",
                "obtain/alltheores:raw_osmium return");
        b.add("osmium", true, "inventory osmium has/alltheores:raw_osmium",
                "smelt/alltheores:osmium_ingot");
        b.add("machine", false, "inventory infuser has/alltheores:osmium_ingot|has/mekanism:ingot_osmium !seen/infuser_craft",
                "craft/mekanism:metallurgic_infuser station/mekanism:metallurgic_infuser machine/mekanism:metallurgic_infuser");
        b.add("steel", false, "inventory machines steel !seen/steel_made",
                "steel");
        b.add("steelhome", true, "inventory steel",
                "obtain/alltheores:steel_ingot photo return");
        b.add("dragon", false, "end !dragon",
                "defeat/minecraft:ender_dragon");
        b.add("back", true, "dragon inventory",
                "hold/minecraft:dragon_egg photo");
        b.add("materials", false, "altar !prepared",
                "materials");
        b.add("star", false, "star inventory !seen/star",
                "obtain/allthetweaks:atm_star");
        b.add("ignite", false, "prepared",
                "star_forged");
        b.add("loop", false, "inventory machines quest/5436157FDFC9633E star",
                "star_forged*2 hold/allthetweaks:atm_star*2 photo");
        b.add("home", true, "graduation overworld",
                "return carry_star photo");
    }
}
