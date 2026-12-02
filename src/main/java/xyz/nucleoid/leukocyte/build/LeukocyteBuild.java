package xyz.nucleoid.leukocyte.build;

import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtInt;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.world.PersistentState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class LeukocyteBuild extends PersistentState {
    public static final String ID = "leukocyte_build";

    // Bumped when the generated limited-mode defaults change. Older saved lists are migrated
    // once, then left alone so later manual edits stick.
    private static final int LIMITED_DEFAULTS_VERSION = 3;

    private final List<BuildArea> areas = new ArrayList<>();
    private final List<String> globalBlockedItems = new ArrayList<>();
    private final List<String> globalBlockedPlayers = new ArrayList<>();
    private final List<String> crackedWhitelist = new ArrayList<>();
    private final List<String> limitedAllowedItems = new ArrayList<>();

    private LeukocyteBuild() {
    }

    public static LeukocyteBuild get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(
            LeukocyteBuild::readNbt,
            LeukocyteBuild::new,
            ID
        );
    }

    public boolean addArea(BuildArea area) {
        for (var existing : this.areas) {
            if (existing.name().equals(area.name())) {
                return false;
            }
        }
        this.areas.add(area);
        this.markDirty();
        return true;
    }

    @Nullable
    public BuildArea removeArea(String name) {
        var it = this.areas.iterator();
        while (it.hasNext()) {
            var area = it.next();
            if (area.name().equals(name)) {
                it.remove();
                this.markDirty();
                return area;
            }
        }
        return null;
    }

    @Nullable
    public BuildArea getArea(String name) {
        for (var area : this.areas) {
            if (area.name().equals(name)) {
                return area;
            }
        }
        return null;
    }

    public void replaceArea(String name, BuildArea newArea) {
        for (int i = 0; i < this.areas.size(); i++) {
            if (this.areas.get(i).name().equals(name)) {
                this.areas.set(i, newArea);
                this.markDirty();
                return;
            }
        }
    }

    public List<BuildArea> getAreas() {
        return this.areas;
    }

    public List<String> getGlobalBlockedItems() {
        return this.globalBlockedItems;
    }

    public boolean addGlobalBlockedItem(String itemId) {
        if (this.globalBlockedItems.contains(itemId)) {
            return false;
        }
        this.globalBlockedItems.add(itemId);
        this.markDirty();
        return true;
    }

    public boolean removeGlobalBlockedItem(String itemId) {
        if (this.globalBlockedItems.remove(itemId)) {
            this.markDirty();
            return true;
        }
        return false;
    }

    public List<String> getGlobalBlockedPlayers() {
        return this.globalBlockedPlayers;
    }

    public boolean addGlobalBlockedPlayer(String playerName) {
        if (this.globalBlockedPlayers.contains(playerName)) {
            return false;
        }
        this.globalBlockedPlayers.add(playerName);
        this.markDirty();
        return true;
    }

    public boolean removeGlobalBlockedPlayer(String playerName) {
        if (this.globalBlockedPlayers.remove(playerName)) {
            this.markDirty();
            return true;
        }
        return false;
    }

    public List<String> getLimitedAllowedItems() {
        return this.limitedAllowedItems;
    }

    public boolean addLimitedAllowedItem(String itemId) {
        if (this.limitedAllowedItems.contains(itemId)) {
            return false;
        }
        this.limitedAllowedItems.add(itemId);
        this.markDirty();
        return true;
    }

    public boolean removeLimitedAllowedItem(String itemId) {
        if (this.limitedAllowedItems.remove(itemId)) {
            this.markDirty();
            return true;
        }
        return false;
    }

    public List<String> getCrackedWhitelist() {
        return this.crackedWhitelist;
    }

    public boolean isCrackedWhitelisted(String playerName) {
        for (String name : this.crackedWhitelist) {
            if (name.equalsIgnoreCase(playerName)) {
                return true;
            }
        }
        return false;
    }

    public boolean addCrackedWhitelistedPlayer(String playerName) {
        if (isCrackedWhitelisted(playerName)) {
            return false;
        }
        this.crackedWhitelist.add(playerName);
        this.markDirty();
        return true;
    }

    public boolean removeCrackedWhitelistedPlayer(String playerName) {
        var it = this.crackedWhitelist.iterator();
        while (it.hasNext()) {
            if (it.next().equalsIgnoreCase(playerName)) {
                it.remove();
                this.markDirty();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isDirty() {
        return true;
    }

    @Override
    public NbtCompound writeNbt(NbtCompound root) {
        var list = new NbtList();
        for (var area : this.areas) {
            var tag = new NbtCompound();
            tag.putString("name", area.name());
            tag.putString("dimension", area.dimension().getValue().toString());

            var subBoxes = new NbtList();
            for (int[] box : area.subBoxes()) {
                var arr = new NbtList();
                for (int v : box) arr.add(NbtInt.of(v));
                subBoxes.add(arr);
            }
            tag.put("sub_boxes", subBoxes);

            var whitelist = new NbtList();
            for (String player : area.whitelist()) {
                whitelist.add(NbtString.of(player));
            }
            tag.put("whitelist", whitelist);
            tag.putBoolean("whitelist_enabled", area.whitelistEnabled());
            tag.putBoolean("limited_mode", area.limitedMode());

            list.add(tag);
        }
        root.put("areas", list);

        var blocked = new NbtList();
        for (String item : this.globalBlockedItems) {
            blocked.add(NbtString.of(item));
        }
        root.put("global_blocked_items", blocked);

        var blockedPlayers = new NbtList();
        for (String player : this.globalBlockedPlayers) {
            blockedPlayers.add(NbtString.of(player));
        }
        root.put("global_blocked_players", blockedPlayers);

        var crackedWl = new NbtList();
        for (String player : this.crackedWhitelist) {
            crackedWl.add(NbtString.of(player));
        }
        root.put("cracked_whitelist", crackedWl);

        var limitedAllowed = new NbtList();
        for (String item : this.limitedAllowedItems) {
            limitedAllowed.add(NbtString.of(item));
        }
        root.put("limited_allowed_items", limitedAllowed);
        root.putInt("limited_allowed_defaults_version", LIMITED_DEFAULTS_VERSION);

        return root;
    }

    private static LeukocyteBuild readNbt(NbtCompound root) {
        var build = new LeukocyteBuild();
        var list = root.getList("areas", NbtElement.COMPOUND_TYPE);
        for (var elem : list) {
            var tag = (NbtCompound) elem;
            String name = tag.getString("name");
            String dimStr = tag.getString("dimension");
            var dimId = Identifier.tryParse(dimStr);
            RegistryKey<net.minecraft.world.World> dimension = dimId != null
                ? RegistryKey.of(RegistryKeys.WORLD, dimId) : null;
            if (dimension == null) continue;

            if (tag.contains("sub_boxes", NbtElement.LIST_TYPE)) {
                var subBoxesList = tag.getList("sub_boxes", NbtElement.LIST_TYPE);
                var subBoxes = new ArrayList<int[]>();
                for (int i = 0; i < subBoxesList.size(); i++) {
                    var arr = subBoxesList.getList(i);
                    if (arr.size() >= 6) {
                        subBoxes.add(new int[]{
                            arr.getInt(0), arr.getInt(1), arr.getInt(2),
                            arr.getInt(3), arr.getInt(4), arr.getInt(5)
                        });
                    }
                }
                if (!subBoxes.isEmpty()) {
                    var wl = new ArrayList<String>();
                    if (tag.contains("whitelist", NbtElement.LIST_TYPE)) {
                        var wlList = tag.getList("whitelist", NbtElement.STRING_TYPE);
                        for (int j = 0; j < wlList.size(); j++) {
                            wl.add(wlList.getString(j));
                        }
                    }
                    boolean wlEnabled = tag.getBoolean("whitelist_enabled");
                    boolean limitedMode = tag.getBoolean("limited_mode");
                    build.areas.add(new BuildArea(name, dimension, subBoxes, wl, wlEnabled, limitedMode));
                }
            } else if (tag.contains("min") && tag.contains("max")) {
                var min = readBlockPos(tag.getCompound("min"));
                var max = readBlockPos(tag.getCompound("max"));
                build.areas.add(new BuildArea(name, dimension, min, max));
            }
        }
        var blocked = root.getList("global_blocked_items", NbtElement.STRING_TYPE);
        var seen = new java.util.LinkedHashSet<String>();
        for (int i = 0; i < blocked.size(); i++) {
            seen.add(blocked.getString(i));
        }
        if (seen.isEmpty()) {
            seen.addAll(getDefaultBlockedItems());
        }
        build.globalBlockedItems.addAll(seen);

        var blockedPlayers = root.getList("global_blocked_players", NbtElement.STRING_TYPE);
        var seenPlayers = new java.util.LinkedHashSet<String>();
        for (int i = 0; i < blockedPlayers.size(); i++) {
            seenPlayers.add(blockedPlayers.getString(i));
        }
        build.globalBlockedPlayers.addAll(seenPlayers);

        var crackedWl = root.getList("cracked_whitelist", NbtElement.STRING_TYPE);
        for (int i = 0; i < crackedWl.size(); i++) {
            build.crackedWhitelist.add(crackedWl.getString(i));
        }

        // Unlike the blocked list, an empty allowed list is a valid configuration (limited
        // mode then allows nothing but the blacklist override), so only fall back to the
        // defaults when the key is completely absent from older save data.
        if (root.contains("limited_allowed_items", NbtElement.LIST_TYPE)) {
            var limited = root.getList("limited_allowed_items", NbtElement.STRING_TYPE);
            for (int i = 0; i < limited.size(); i++) {
                build.limitedAllowedItems.add(limited.getString(i));
            }

            int defaultsVersion = root.getInt("limited_allowed_defaults_version");

            // Version 0 lists were generated before the first Yuushya tab was included.
            if (defaultsVersion < 1) {
                for (String path : YUUSHYA_BLOCKS) {
                    String itemId = "yuushya:" + path;
                    if (!build.limitedAllowedItems.contains(itemId)) {
                        build.limitedAllowedItems.add(itemId);
                    }
                }
            }

            // Older versions allowed items that should not be buildable in limited mode.
            // Drop the full current disallowed set from saved lists once so existing worlds
            // match the new defaults. The set is cumulative, so this is safe for every
            // version below the current one.
            if (defaultsVersion < LIMITED_DEFAULTS_VERSION) {
                build.limitedAllowedItems.removeAll(LIMITED_DISALLOWED_DEFAULT_ITEMS);
            }

            if (defaultsVersion < LIMITED_DEFAULTS_VERSION) {
                build.markDirty();
            }
        } else {
            build.limitedAllowedItems.addAll(getDefaultLimitedAllowedItems());
        }

        return build;
    }

    private static net.minecraft.util.math.BlockPos readBlockPos(NbtCompound tag) {
        return new net.minecraft.util.math.BlockPos(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"));
    }

    // Vanilla storage blocks and ores that limited build mode keeps out of builders' hands.
    // Decorative metal blocks (bars, doors, trapdoors, chains, rails, cut copper and so on)
    // stay allowed on purpose; only the valuable storage forms are blocked.
    private static final Set<String> LIMITED_BLOCKED_VANILLA_BLOCKS = Set.of(
        "iron_block", "gold_block", "netherite_block",
        "raw_iron_block", "raw_copper_block", "raw_gold_block",
        "copper_block", "exposed_copper", "weathered_copper", "oxidized_copper",
        "waxed_copper_block", "waxed_exposed_copper", "waxed_weathered_copper", "waxed_oxidized_copper",
        "ancient_debris"
    );

    // Item ids that limited build mode keeps off the allowed list even though they are vanilla
    // block items. Shulker boxes are listed explicitly because their ids are colour-prefixed.
    private static final Set<String> LIMITED_DISALLOWED_DEFAULT_ITEMS = Set.of(
        "minecraft:beacon",
        "minecraft:conduit",
        "minecraft:emerald_block",
        "minecraft:diamond_block",
        "minecraft:cake",
        "minecraft:pumpkin_pie",
        "minecraft:sculk_catalyst",
        "minecraft:sculk_shrieker",
        "minecraft:shulker_box",
        "minecraft:white_shulker_box",
        "minecraft:orange_shulker_box",
        "minecraft:magenta_shulker_box",
        "minecraft:light_blue_shulker_box",
        "minecraft:yellow_shulker_box",
        "minecraft:lime_shulker_box",
        "minecraft:pink_shulker_box",
        "minecraft:gray_shulker_box",
        "minecraft:light_gray_shulker_box",
        "minecraft:cyan_shulker_box",
        "minecraft:purple_shulker_box",
        "minecraft:blue_shulker_box",
        "minecraft:brown_shulker_box",
        "minecraft:green_shulker_box",
        "minecraft:red_shulker_box",
        "minecraft:black_shulker_box",
        "minecraft:budding_amethyst",
        "minecraft:amethyst_cluster",
        "minecraft:large_amethyst_bud",
        "minecraft:medium_amethyst_bud",
        "minecraft:small_amethyst_bud",
        "minecraft:tnt",
        "minecraft:ender_chest",
        "minecraft:hopper",
        "minecraft:dropper",
        "minecraft:dispenser",
        "minecraft:bedrock",
        "minecraft:spawner",
        "minecraft:dragon_egg",
        "minecraft:chorus_flower",
        "minecraft:redstone_block"
    );

    // The first "Yuushya Blocks" tab of the Yuushya Blocks shop script. Only the path is
    // listed; every entry is resolved in the yuushya namespace below.
    private static final List<String> YUUSHYA_BLOCKS = List.of(
        "columned_sandstone_a", "columned_sandstone_b", "sandstone_acrylic", "japanese_wall", "tatami",
        "tatami_rotated", "straw_mat_a", "straw_mat_b", "grass", "a_metal_blindwall_0", "a_metal_blindwall_1",
        "b_metal_blindwall_0", "b_metal_blindwall_1", "blue_metal", "familymart_acrylic_top",
        "familymart_acrylic_bottom", "warning_sign", "tree_base", "colorful_acrylic", "wore_metal",
        "decorative_black_wool", "decorative_blue_wool", "decorative_brown_wool", "decorative_cyan_wool",
        "decorative_gray_wool", "decorative_green_wool", "decorative_light_blue_wool",
        "decorative_light_gray_wool", "decorative_lime_wool", "decorative_magenta_wool", "decorative_orange_wool",
        "decorative_pink_wool", "decorative_purple_wool", "decorative_red_wool", "decorative_white_wool",
        "decorative_yellow_wool", "decorative_black_wool_plain", "decorative_blue_wool_plain",
        "decorative_brown_wool_plain", "decorative_cyan_wool_plain", "decorative_gray_wool_plain",
        "decorative_green_wool_plain", "decorative_light_blue_wool_plain", "decorative_light_gray_wool_plain",
        "decorative_lime_wool_plain", "decorative_magenta_wool_plain", "decorative_orange_wool_plain",
        "decorative_pink_wool_plain", "decorative_purple_wool_plain", "decorative_red_wool_plain",
        "decorative_yellow_wool_plain", "decorative_white_wool_plain", "market_block_blue", "market_block_brown",
        "market_block_green", "market_block_light_gray", "market_block_mixed", "market_block_purple",
        "market_block_red", "quartz_acrylic", "black_framed_acrylic", "black_framed_acrylic_alt",
        "light_blue_framed_acrylic", "light_blue_framed_acrylic_alt", "lime_framed_acrylic",
        "lime_framed_acrylic_alt", "red_framed_acrylic", "red_framed_acrylic_alt", "yellow_framed_acrylic",
        "yellow_framed_acrylic_alt", "blue_framed_acrylic", "blue_framed_acrylic_alt", "purple_framed_acrylic",
        "purple_framed_acrylic_alt", "a_black_blindwall", "b_black_blindwall", "a_blue_blindwall",
        "b_blue_blindwall", "a_brown_blindwall", "b_brown_blindwall", "a_cyan_blindwall", "b_cyan_blindwall",
        "a_gray_blindwall", "b_gray_blindwall", "a_green_blindwall", "b_green_blindwall", "a_light_blue_blindwall",
        "b_light_blue_blindwall", "a_light_gray_blindwall", "b_white_blindwall", "a_yellow_blindwall",
        "b_yellow_blindwall", "a_black_horizontal_compact", "b_black_horizontal_compact",
        "a_black_vertical_compact", "b_black_vertical_compact", "a_blue_horizontal_compact",
        "b_blue_horizontal_compact", "a_blue_vertical_compact", "b_blue_vertical_compact",
        "a_brown_horizontal_compact", "b_brown_horizontal_compact", "a_brown_vertical_compact",
        "b_brown_vertical_compact", "a_cyan_horizontal_compact", "b_cyan_horizontal_compact",
        "a_cyan_vertical_compact", "b_cyan_vertical_compact", "a_gray_horizontal_compact",
        "b_gray_horizontal_compact", "a_gray_vertical_compact", "b_gray_vertical_compact",
        "a_green_horizontal_compact", "b_green_horizontal_compact", "a_green_vertical_compact",
        "b_green_vertical_compact", "a_light_blue_horizontal_compact", "b_light_blue_horizontal_compact",
        "a_light_blue_vertical_compact", "b_light_blue_vertical_compact", "a_light_gray_horizontal_compact",
        "b_light_gray_horizontal_compact", "a_light_gray_vertical_compact", "b_light_gray_vertical_compact",
        "a_lime_horizontal_compact", "b_lime_horizontal_compact", "a_lime_vertical_compact",
        "b_lime_vertical_compact", "a_magenta_horizontal_compact", "b_magenta_horizontal_compact",
        "a_magenta_vertical_compact", "b_magenta_vertical_compact", "a_orange_horizontal_compact",
        "b_orange_horizontal_compact", "a_orange_vertical_compact", "b_orange_vertical_compact",
        "a_pink_horizontal_compact", "b_pink_horizontal_compact", "a_pink_vertical_compact",
        "b_pink_vertical_compact", "a_purple_horizontal_compact", "b_purple_horizontal_compact",
        "a_purple_vertical_compact", "b_purple_vertical_compact", "a_red_horizontal_compact",
        "b_red_horizontal_compact", "a_red_vertical_compact", "b_red_vertical_compact",
        "a_white_horizontal_compact", "b_white_horizontal_compact", "a_white_vertical_compact",
        "b_white_vertical_compact", "a_yellow_horizontal_compact", "b_yellow_horizontal_compact",
        "a_yellow_vertical_compact", "b_yellow_vertical_compact", "black_concrete_top", "blue_concrete_top",
        "brown_concrete_top", "cyan_concrete_top", "gray_concrete_top", "green_concrete_top",
        "light_blue_concrete_top", "light_gray_concrete_top", "lime_concrete_top", "magenta_concrete_top",
        "orange_concrete_top", "pink_concrete_top", "red_concrete_top", "purple_concrete_top",
        "white_concrete_top", "yellow_concrete_top", "black_acrylic", "blue_acrylic", "brown_acrylic",
        "cyan_acrylic", "gray_acrylic", "green_acrylic", "light_blue_acrylic", "light_gray_acrylic",
        "lime_acrylic", "magenta_acrylic", "orange_acrylic", "pink_acrylic", "purple_acrylic", "red_acrylic",
        "white_acrylic", "yellow_acrylic", "horizontal_chiseled_black_acrylic",
        "horizontal_chiseled_black_acrylic_alt", "vertical_chiseled_black_acrylic",
        "vertical_chiseled_black_acrylic_alt", "horizontal_chiseled_light_blue_acrylic",
        "horizontal_chiseled_light_blue_acrylic_alt", "vertical_chiseled_light_blue_acrylic",
        "vertical_chiseled_light_blue_acrylic_alt", "horizontal_chiseled_lime_acrylic",
        "horizontal_chiseled_lime_acrylic_alt", "vertical_chiseled_lime_acrylic",
        "vertical_chiseled_lime_acrylic_alt", "horizontal_chiseled_red_acrylic",
        "horizontal_chiseled_red_acrylic_alt", "vertical_chiseled_red_acrylic",
        "vertical_chiseled_red_acrylic_alt", "horizontal_chiseled_yellow_acrylic",
        "horizontal_chiseled_yellow_acrylic_alt", "vertical_chiseled_yellow_acrylic",
        "vertical_chiseled_yellow_acrylic_alt", "horizontal_chiseled_blue_acrylic",
        "horizontal_chiseled_blue_acrylic_alt", "vertical_chiseled_blue_acrylic",
        "vertical_chiseled_blue_acrylic_alt", "horizontal_chiseled_purple_acrylic",
        "horizontal_chiseled_purple_acrylic_alt", "vertical_chiseled_purple_acrylic",
        "vertical_chiseled_purple_acrylic_alt", "road_marking_0", "road_marking_1", "road_marking_2",
        "road_marking_3", "road_marking_4", "road_marking_5", "road_marking_6", "road_marking_7",
        "road_marking_arrow_backward", "road_marking_arrow_forward", "road_marking_arrow_left",
        "road_marking_arrow_right"
    );

    // The "Extra Shapes" tab of the Yuushya Blocks shop script. Only the path is listed;
    // every entry is resolved in the yuushya namespace below.
    private static final List<String> YUUSHYA_EXTRA_SHAPES = List.of(
        "stairs", "slab", "side_slab", "ridge", "half_slab", "half_side_slab", "column", "post",
        "pole", "stick", "horizontal_column", "horizontal_post", "horizontal_pole", "horizontal_stick",
        "snow_layer", "platform", "white_bow_gift_box", "black_bow_gift_box", "white_bow_small_gift_box",
        "black_bow_small_gift_box", "decorative_shelf", "mounted_fern_pot", "frame_top", "frame_bottom",
        "frame_left", "frame_right", "fence", "fence_corner", "new_fence", "bucket", "hollow_stairs",
        "handrail_left", "handrail_middle", "handrail_right", "cart", "board", "bottle_container",
        "warning_slab", "roof_0", "roof_1", "roof_2", "roof_3", "roof_ridge_0", "roof_ridge_1",
        "roof_ridge_2", "roof_ridge_3", "roof_corner_0_outer", "roof_corner_0_inner",
        "roof_corner_1_outer", "roof_corner_1_inner", "roof_corner_2_outer", "roof_corner_2_inner",
        "roof_corner_3_outer", "roof_corner_3_inner", "iron_ladder", "iron_ladder_top", "road_fence",
        "sideway_road_fence", "stone_fence", "stone_handrail_left", "stone_handrail_right",
        "stone_handrail_middle", "iron_fence", "black_iron_fence", "tall_classical_fence",
        "iron_hollow_stairs_0", "iron_hollow_stairs_1", "tall_iron_fence_middle_support",
        "tall_iron_fence_middle", "tall_iron_fence_left", "tall_iron_fence_right",
        "tall_iron_fence_stairs", "tall_iron_fence_stairs_sym", "black_tall_iron_fence_middle_support",
        "black_tall_iron_fence_middle", "black_tall_iron_fence_left", "black_tall_iron_fence_right",
        "black_tall_iron_fence_stairs", "black_tall_iron_fence_stairs_sym", "white_curtain",
        "red_curtain", "blue_curtain", "yellow_curtain", "cyan_curtain", "grille_0", "grille_1",
        "grille_2", "retaining_wall", "retaining_wall_top", "retaining_wall_corner",
        "retaining_wall_top_corner", "half_carved_retaining_wall_0", "half_carved_retaining_wall_1",
        "half_hollow_retaining_wall_0", "half_hollow_retaining_wall_1",
        "half_carved_retaining_wall_top_0", "half_carved_retaining_wall_top_1",
        "half_hollow_retaining_wall_top_0", "half_hollow_retaining_wall_top_1", "white_wall_frame",
        "pale_wall_frame", "stone_wall_frame", "marble_column", "marble_fence",
        "classical_white_window_sideway_frame", "elaborate_white_window_sideway_frame",
        "classical_white_window_bottom", "classical_white_window_top", "classical_white_window_top_round",
        "classical_half_round_windows_frame_top_left", "classical_half_round_windows_frame_top_right",
        "classical_white_window_top_round_alt", "classical_white_trim", "classical_white_door_top",
        "tiles_fix_lower", "tiles_fix_upper", "orange_tile_lower", "orange_tile_upper",
        "orange_tile_ridge_upper", "orange_tile_ridge_lower", "orange_tile_with_ridge_upper",
        "orange_tile_with_ridge_lower", "dark_tile_lower", "dark_tile_upper", "dark_tile_ridge_upper",
        "dark_tile_ridge_lower", "dark_tile_with_ridge_upper", "dark_tile_with_ridge_lower",
        "gray_tile_lower", "gray_tile_upper", "gray_tile_ridge_upper", "gray_tile_ridge_lower",
        "gray_tile_with_ridge_upper", "gray_tile_with_ridge_lower", "blue_tile_lower", "blue_tile_upper",
        "blue_tile_ridge_upper", "blue_tile_ridge_lower", "blue_tile_with_ridge_upper",
        "blue_tile_with_ridge_lower", "pale_tile_lower", "pale_tile_upper", "pale_tile_ridge_upper",
        "pale_tile_ridge_lower", "pale_tile_with_ridge_upper", "pale_tile_with_ridge_lower",
        "orange_tile_outer_corner_upper", "orange_tile_inner_corner_upper",
        "orange_tile_outer_corner_lower", "orange_tile_inner_corner_lower",
        "dark_tile_outer_corner_upper", "dark_tile_inner_corner_upper", "dark_tile_outer_corner_lower",
        "dark_tile_inner_corner_lower", "gray_tile_outer_corner_upper", "gray_tile_inner_corner_upper",
        "gray_tile_outer_corner_lower", "gray_tile_inner_corner_lower", "blue_tile_outer_corner_upper",
        "blue_tile_inner_corner_upper", "blue_tile_outer_corner_lower", "blue_tile_inner_corner_lower",
        "pale_tile_outer_corner_upper", "pale_tile_inner_corner_upper", "pale_tile_outer_corner_lower",
        "pale_tile_inner_corner_lower"
    );

    private static boolean isLimitedBlockedVanillaBlock(String path) {
        if (LIMITED_BLOCKED_VANILLA_BLOCKS.contains(path)) {
            return true;
        }
        return path.endsWith("_ore");
    }

    public static List<String> getDefaultLimitedAllowedItems() {
        var defaults = new java.util.LinkedHashSet<String>();

        for (var item : Registries.ITEM) {
            var id = Registries.ITEM.getId(item);
            if (!id.getNamespace().equals("minecraft")) continue;
            if (!(item instanceof net.minecraft.item.BlockItem)) continue;
            if (isLimitedBlockedVanillaBlock(id.getPath())) continue;
            defaults.add(id.toString());
        }

        defaults.removeAll(LIMITED_DISALLOWED_DEFAULT_ITEMS);

        for (String path : YUUSHYA_BLOCKS) {
            defaults.add("yuushya:" + path);
        }
        for (String path : YUUSHYA_EXTRA_SHAPES) {
            defaults.add("yuushya:" + path);
        }

        return new ArrayList<>(defaults);
    }

    public static List<String> getDefaultBlockedItems() {
        var defaults = new ArrayList<String>();

        var blockedNamespaces = Set.of("cyberwarecore", "tacz", "automobility", "customnpcs", "bbs", "armourers_workshop", "coins", "mtr");

        for (var item : Registries.ITEM) {
            var id = Registries.ITEM.getId(item);
            String namespace = id.getNamespace();
            String path = id.getPath();

            if (blockedNamespaces.contains(namespace)) {
                defaults.add(id.toString());
                continue;
            }

            if (!namespace.equals("minecraft")) continue;

            if (path.endsWith("_spawn_egg")
                || path.endsWith("_shulker_box")
                || path.equals("chest")
                || path.equals("ender_chest")
                || path.equals("trapped_chest")
                || path.endsWith("_boat")
                || path.endsWith("_raft")) {
                defaults.add(id.toString());
            }
        }

        return defaults;
    }
}
