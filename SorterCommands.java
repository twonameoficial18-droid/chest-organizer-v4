package com.example.sorter;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.BlockHitResult;

import java.util.*;

/**
 * Lógica única dos comandos. É chamada por dois caminhos:
 * Chamada pelo comando nativo "#sorter ..." registrado no Baritone (ver BaritoneCommandBridge).
 * Nada aqui é enviado ao servidor.
 */
public final class SorterCommands {
    private SorterCommands() {}

    public static final List<String> NAMES = List.of("start", "stop", "scan", "radius", "status", "category",
            "categories", "collect", "get", "find", "chests", "pause", "resume", "delay", "trapped", "barrels", "whitelist", "keep", "custom", "assign", "protect", "unprotect", "pull", "gui", "help");

    public static void run(List<String> a) {
        SorterConfig cfg = SorterConfig.get();
        String cmd = a.isEmpty() ? "help" : a.get(0).toLowerCase(Locale.ROOT);
        switch (cmd) {
            case "start" -> SorterMod.start(SortTask.Mode.ORGANIZE, null);
            case "stop" -> SorterMod.stopTask("Interrompido pelo jogador.");
            case "scan" -> SorterMod.start(SortTask.Mode.SCAN, null);
            case "collect", "juntar" -> {
                if (a.size() < 2) { SorterMod.say("Uso: #sorter collect <categoria>  (ex.: #sorter collect wood)"); return; }
                String id = a.get(1).toLowerCase(Locale.ROOT);
                if (Category.byId(id) == null && !cfg.customCategories.containsKey(id)) {
                    SorterMod.say("Categoria desconhecida: " + id + ". Veja '#sorter categories'."); return;
                }
                SorterMod.startCollect(id);
            }
            case "status" -> SorterMod.statusLines().forEach(SorterMod::say);
            case "pause" -> { if (SorterMod.task != null && SorterMod.task.isRunning()) SorterMod.task.pause(); else SorterMod.say("Nada em execução."); }
            case "resume" -> { if (SorterMod.task != null && SorterMod.task.isRunning()) SorterMod.task.resume(); else SorterMod.say("Nada em execução."); }
            case "get", "pegar" -> {
                String id = a.size() > 1 ? parseItem(a.get(1)) : null;
                if (id == null) { SorterMod.say("Uso: #sorter get <item>  (ex.: #sorter get minecraft:diamond)"); return; }
                SorterMod.startGet(id);
            }
            case "find", "achar" -> find(a);
            case "chests", "baus" -> listChests();
            case "delay" -> {
                try {
                    int d = Integer.parseInt(a.get(1));
                    if (d < 1 || d > 20) throw new NumberFormatException();
                    cfg.clickDelayTicks = d; cfg.save();
                    SorterMod.say("Intervalo entre cliques: " + d + " ticks (maior = mais seguro em servidores).");
                } catch (Exception e) { SorterMod.say("Uso: #sorter delay <1-20>   (atual: " + cfg.clickDelayTicks + ")"); }
            }
            case "trapped" -> {
                if (a.size() > 1) { cfg.includeTrappedChests = a.get(1).equalsIgnoreCase("on"); cfg.save(); }
                SorterMod.say("Baús trapped (com redstone): " + (cfg.includeTrappedChests ? "incluídos" : "ignorados"));
            }
            case "barrels" -> {
                if (a.size() > 1) { cfg.includeBarrels = a.get(1).equalsIgnoreCase("on"); cfg.save(); }
                SorterMod.say("Barris: " + (cfg.includeBarrels ? "incluídos" : "ignorados"));
            }
            case "gui" -> SorterMod.pendingGui = true; // aberto no próximo tick, depois que o chat fechar
            case "radius" -> {
                try {
                    int r = Integer.parseInt(a.get(1));
                    if (r < 1 || r > 64) throw new NumberFormatException();
                    cfg.radius = r; cfg.save();
                    SorterMod.say("Raio definido para " + r + ".");
                } catch (Exception e) { SorterMod.say("Uso: #sorter radius <1-64>"); }
            }
            case "category" -> {
                if (a.size() < 2) { SorterMod.say("Uso: #sorter category <id>. Veja '#sorter categories'."); return; }
                String id = a.get(1).toLowerCase(Locale.ROOT);
                if (Category.byId(id) == null && !cfg.customCategories.containsKey(id)) {
                    SorterMod.say("Categoria desconhecida: " + id); return;
                }
                SorterMod.start(SortTask.Mode.ORGANIZE, id);
            }
            case "categories" -> {
                for (Category c : Category.values()) SorterMod.say(c.id + " - " + c.label);
                cfg.customCategories.forEach((k, v) -> SorterMod.say(k + " - personalizada (" + v.size() + " itens)"));
            }
            case "whitelist" -> editList(cfg.whitelist, a, "whitelist");
            case "keep" -> editList(cfg.keep, a, "keep");
            case "custom" -> custom(a);
            case "assign" -> assign(a);
            case "protect", "unprotect" -> protect(cmd.equals("protect"));
            case "pull" -> {
                if (a.size() < 2) { SorterMod.say("pull = " + (cfg.pullMisplaced ? "on" : "off")); return; }
                cfg.pullMisplaced = a.get(1).equalsIgnoreCase("on"); cfg.save();
                SorterMod.say("Realocar itens fora de lugar: " + (cfg.pullMisplaced ? "ligado" : "desligado"));
            }
            default -> {
                SorterMod.say("Comandos: " + String.join(", ", NAMES));
                SorterMod.say("Exemplos: #sorter get minecraft:diamond | #sorter find minecraft:diamond | #sorter chests | #sorter start | #sorter assign wood + #sorter collect wood | #sorter radius 30 | #sorter category blocks | "
                        + "#sorter whitelist add minecraft:diamond");
            }
        }
    }

    /** Onde está um item (usa o conteúdo lido no último scan/organização). */
    private static void find(List<String> a) {
        String id = a.size() > 1 ? parseItem(a.get(1)) : null;
        if (id == null) { SorterMod.say("Uso: #sorter find <item>"); return; }
        List<ChestInfo> cs = SorterMod.task != null ? SorterMod.task.chests : SorterMod.lastChests;
        if (cs.stream().noneMatch(c -> c.scanned)) { SorterMod.say("Nenhum baú lido ainda. Rode '#sorter scan' primeiro."); return; }
        List<ChestInfo> hit = cs.stream().filter(c -> c.contents.getOrDefault(id, 0) > 0)
                .sorted((x, y) -> y.contents.get(id) - x.contents.get(id)).toList();
        if (hit.isEmpty()) { SorterMod.say(id + " não encontrado nos baús lidos."); return; }
        int total = hit.stream().mapToInt(c -> c.contents.get(id)).sum();
        SorterMod.say(id + ": " + total + " no total, em " + hit.size() + " baús.");
        for (ChestInfo c : hit.stream().limit(8).toList())
            SorterMod.say("  " + c.contents.get(id) + "x em " + c.pos.toShortString());
        if (hit.size() > 8) SorterMod.say("  ... e mais " + (hit.size() - 8) + " baús.");
    }

    /** Lista os baús conhecidos: posição, categoria, espaço e avisos. */
    private static void listChests() {
        List<ChestInfo> cs = SorterMod.task != null ? SorterMod.task.chests : SorterMod.lastChests;
        if (cs.isEmpty()) { SorterMod.say("Nenhum baú conhecido. Rode '#sorter scan'."); return; }
        SorterMod.say(cs.size() + " baús:");
        for (ChestInfo c : cs.stream().limit(15).toList()) {
            String flags = (c.large ? " grande" : "") + (c.protectedChest ? " PROTEGIDO" : "")
                    + (c.inaccessible ? " INACESSÍVEL" : "") + (c.noSpace() ? " SEM ESPAÇO" : "");
            SorterMod.say("  " + c.pos.toShortString() + " - "
                    + (c.category == null ? "sem categoria" : Category.labelOf(c.category))
                    + (c.scanned ? ", " + c.freeSlots + " slots livres" : ", não lido") + flags);
        }
        if (cs.size() > 15) SorterMod.say("  ... e mais " + (cs.size() - 15) + ".");
    }

    private static String parseItem(String raw) {
        String id = raw.contains(":") ? raw : "minecraft:" + raw;
        return BuiltInRegistries.ITEM.keySet().stream().anyMatch(k -> k.toString().equals(id)) ? id : null;
    }

    /** add | remove | list | clear para whitelist e keep. */
    private static void editList(Set<String> set, List<String> a, String name) {
        String op = a.size() > 1 ? a.get(1).toLowerCase(Locale.ROOT) : "list";
        switch (op) {
            case "add", "remove" -> {
                if (a.size() < 3) { SorterMod.say("Uso: #sorter " + name + " " + op + " <item>"); return; }
                String id = parseItem(a.get(2));
                if (id == null) { SorterMod.say("Item inexistente: " + a.get(2)); return; }
                if (op.equals("add")) set.add(id); else set.remove(id);
                SorterConfig.get().save();
                SorterMod.say(id + (op.equals("add") ? " adicionado à " : " removido da ") + name + ".");
            }
            case "clear" -> { set.clear(); SorterConfig.get().save(); SorterMod.say(name + " limpa."); }
            default -> SorterMod.say(name + " (" + set.size() + "): " + (set.isEmpty() ? "vazia" : String.join(", ", set)));
        }
    }

    /** custom create|add|remove|delete|list <nome> [item]. */
    private static void custom(List<String> a) {
        SorterConfig cfg = SorterConfig.get();
        String op = a.size() > 1 ? a.get(1).toLowerCase(Locale.ROOT) : "list";
        if (op.equals("list")) {
            cfg.customCategories.forEach((k, v) -> SorterMod.say(k + ": " + String.join(", ", v)));
            return;
        }
        if (a.size() < 3) { SorterMod.say("Uso: #sorter custom <create|delete|add|remove|list> <nome> [item]"); return; }
        String name = a.get(2).toLowerCase(Locale.ROOT);
        if (Category.byId(name) != null) { SorterMod.say("Nome reservado por categoria embutida."); return; }
        switch (op) {
            case "create" -> cfg.customCategories.computeIfAbsent(name, k -> new LinkedHashSet<>());
            case "delete" -> cfg.customCategories.remove(name);
            case "add", "remove" -> {
                Set<String> items = cfg.customCategories.get(name);
                String id = a.size() > 3 ? parseItem(a.get(3)) : null;
                if (items == null || id == null) { SorterMod.say("Categoria ou item inválido."); return; }
                if (op.equals("add")) items.add(id); else items.remove(id);
            }
            default -> { SorterMod.say("Operação desconhecida: " + op); return; }
        }
        cfg.save();
        SorterMod.say("Categoria personalizada '" + name + "' atualizada.");
    }

    private static String targetedChestKey() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit)) return null;
        BlockPos pos = ChestScanner.canonical(mc.level, hit.getBlockPos());
        if (pos == null) return null;
        return SorterConfig.key(ChestScanner.dimensionOf(mc.level), pos);
    }

    /** assign <categoria|none>: fixa a categoria do baú que o jogador está olhando. */
    private static void assign(List<String> a) {
        SorterConfig cfg = SorterConfig.get();
        String key = targetedChestKey();
        if (key == null) { SorterMod.say("Olhe para um baú."); return; }
        if (a.size() < 2) { SorterMod.say("Uso: #sorter assign <categoria|none>"); return; }
        String id = a.get(1).toLowerCase(Locale.ROOT);
        if (id.equals("none")) cfg.chestAssignments.remove(key);
        else if (Category.byId(id) != null || cfg.customCategories.containsKey(id)) cfg.chestAssignments.put(key, id);
        else { SorterMod.say("Categoria desconhecida: " + id); return; }
        cfg.save();
        SorterMod.say("Baú atribuído a: " + id);
    }

    private static void protect(boolean on) {
        SorterConfig cfg = SorterConfig.get();
        String key = targetedChestKey();
        if (key == null) { SorterMod.say("Olhe para um baú."); return; }
        if (on) cfg.protectedChests.add(key); else cfg.protectedChests.remove(key);
        cfg.save();
        SorterMod.say(on ? "Baú protegido: nenhum item será retirado dele." : "Proteção removida.");
    }
}
