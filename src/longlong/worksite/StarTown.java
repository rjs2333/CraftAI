package longlong.worksite;

/** The stall, the managed counter and the village keep separate receipts. */
final class StarTown {
    private StarTown() {}

    static void shop(StarDeck.Builder b) {
        b.add("emerald", true, "inventory !sale villager|base",
                "shop/opening");
        b.add("counter", true, "inventory",
                "craft/minecraft:chest station/minecraft:chest shop_stock");
        b.add("pantry", true, "inventory",
                "craft/minecraft:bread shop_stock/pantry");
        b.add("caravan", false, "inventory",
                "return shop_stock");
        b.add("evening", true, "inventory overworld",
                "shop_stock sunset station/minecraft:torch photo");
        b.add("salvage", false, "inventory survival",
                "defeat/minecraft:zombie shop_stock/salvage");
        b.add("new_goods", false, "inventory sale villager",
                "shop/new_goods");
        b.add("neighbors", false, "inventory regular villager",
                "shop/new_face");
        b.add("rounds", true, "inventory regular villager",
                "shop/regular");
        b.add("welcome", true, "inventory cooperation regular villager",
                "shop_visit");
        b.add("appointment", false, "inventory cooperation regular villager",
                "shop_visit shop/served");
        b.add("shift", true, "inventory cooperation machines villager",
                "shop/managed");
        b.add("partners", false, "inventory cooperation machines base villager",
                "shop/managed shop/regular");
        b.add("market", false, "inventory sale villager",
                "shop/new_goods shop/new_face shop/regular");
        b.add("hand", false, "inventory cooperation machines villager",
                "shop_order/hand");
        b.add("post", true, "inventory cooperation machines villager",
                "shop_order/note");
    }

    static void wish(StarDeck.Builder b) {
        // These pages can close only once. Never ask for a preparatory step that
        // could still be pending when the player completes the old promise.
        b.add("frame", true, "inventory wish/frame",
                "wish/frame");
        b.add("cottage", true, "wish/cottage",
                "wish/cottage");
        b.add("wool", false, "wish/wool",
                "wish/wool");
        b.add("bee", true, "wish/bee iron|has/minecraft:name_tag|creative",
                "wish/bee");
        b.add("rail", false, "wish/rail iron|has/minecraft:minecart|creative",
                "wish/rail");

        b.add("planter", true, "",
                "smelt/minecraft:brick*3 craft/minecraft:flower_pot station/minecraft:flower_pot");
        b.add("grove", false, "survival",
                "defeat/minecraft:skeleton craft/minecraft:bone_meal sapling");
        b.add("picnic", true, "survival",
                "craft/minecraft:bread boat eat");
        b.add("wildflower", false, "inventory",
                "obtain/minecraft:dandelion return station/minecraft:dandelion");
        b.add("morning", true, "overworld",
                "sleep dawn photo");
        b.add("angler", true, "iron|has/minecraft:fishing_rod|creative",
                "fish smelt/minecraft:cooked_cod");
        b.add("atlas", false, "iron",
                "craft/minecraft:compass craft/minecraft:map return");
        b.add("library", false, "inventory diamonds",
                "hold/minecraft:diamond*2 craft/minecraft:enchanting_table station/minecraft:bookshelf station/minecraft:enchanting_table");
        b.add("glow", false, "inventory overworld nether",
                "visit/minecraft:the_nether obtain/minecraft:glowstone_dust*4 visit/minecraft:overworld craft/minecraft:glowstone station/minecraft:glowstone");
        b.add("watch", false, "overworld survival",
                "sunset defeat/minecraft:spider dawn");
        b.add("birthday", true, "inventory iron",
                "hold/minecraft:milk_bucket*3 craft/minecraft:cake station/minecraft:cake");
    }

    /** Use the ledger before the trade, not the entry the trade has just created. */
    static String saleTarget(ShopBook.Totals before, boolean served) {
        if (served) return "served";
        if (before.returning()) return "regular";
        return before.sales() == 0 ? "new_goods" : "new_face";
    }

    static String stockTarget(String product, int stock, int reserve) {
        if (stock <= reserve) return null;
        if (product.equals("minecraft:bread") && reserve > 0) return "pantry";
        if (product.equals("minecraft:rotten_flesh")) return "salvage";
        return "";
    }
}
