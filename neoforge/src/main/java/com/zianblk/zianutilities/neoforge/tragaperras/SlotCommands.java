package com.zianblk.zianutilities.neoforge.tragaperras;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.zianblk.zianutilities.core.tragaperras.SlotLedger;
import com.zianblk.zianutilities.neoforge.Tr;
import com.zianblk.zianutilities.neoforge.UtilitiesPermissions;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import com.zianblk.zianutilities.neoforge.pase.SlotPrizes;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** /ZianUtilities tragaperras ...: every subcommand is admin only (explicit .requires, because Youer opens the root to everybody). */
public final class SlotCommands {
  private static final String NODE = "admin.tragaperras";

  private SlotCommands() {}

  private static boolean admin(CommandSourceStack s) { return UtilitiesPermissions.opOnly(s, NODE); }

  public static void onRegisterCommands(RegisterCommandsEvent event) {
    var root = Commands.literal("tragaperras").requires(SlotCommands::admin);
    root.then(Commands.literal("editor").requires(SlotCommands::admin).executes(SlotCommands::editor));
    root.then(Commands.literal("dar").requires(SlotCommands::admin).executes(c -> give(c, c.getSource().getPlayerOrException()))
        .then(Commands.argument("player", EntityArgument.player()).executes(c -> give(c, EntityArgument.getPlayer(c, "player")))));
    root.then(Commands.literal("asignar").requires(SlotCommands::admin)
        .then(Commands.argument("perfil", StringArgumentType.word()).executes(SlotCommands::assign)));
    root.then(Commands.literal("revisar").requires(SlotCommands::admin)
        .then(Commands.argument("player", EntityArgument.player()).executes(SlotCommands::review)));
    root.then(Commands.literal("resolver").requires(SlotCommands::admin)
        .then(Commands.argument("player", EntityArgument.player())
            .then(Commands.argument("tirada", StringArgumentType.word()).suggests((c, b) -> suggest(c, b))
                .then(Commands.literal("cobrado").then(Commands.argument("evidencia", StringArgumentType.greedyString()).executes(c -> resolve(c, true))))
                .then(Commands.literal("no_cobrado").then(Commands.argument("evidencia", StringArgumentType.greedyString()).executes(c -> resolve(c, false)))))));
    event.getDispatcher().register(Commands.literal(ZianUtilitiesMod.COMMAND_ROOT).requires(source -> true).then(root));
  }

  private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(CommandContext<CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
    try {
      return SharedSuggestionProvider.suggest(SlotPrizes.review(EntityArgument.getPlayer(c, "player").getUUID()).stream().map(e -> e.id.toString()).toList(), b);
    } catch (Exception unavailable) {
      return b.buildFuture();
    }
  }

  private static BlockPos looked(ServerPlayer p) {
    HitResult hit = p.pick(6.0, 1.0F, false);
    return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK && SlotNetwork.machine(p, block.getBlockPos()) != null ? block.getBlockPos() : null;
  }

  private static int editor(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
    ServerPlayer p = c.getSource().getPlayerOrException();
    SlotNetwork.openEditor(p, looked(p));
    return Command.SINGLE_SUCCESS;
  }

  private static int give(CommandContext<CommandSourceStack> c, ServerPlayer target) {
    ItemStack stack = new ItemStack(SlotRegistry.ITEM.get());
    if (!target.getInventory().add(stack)) target.drop(stack, false);
    SlotModule.LOG.info("[ZIAN-AUDIT] action=slot_give admin={} target={}", c.getSource().getEntity() == null ? "console" : c.getSource().getEntity().getUUID(), target.getUUID());
    c.getSource().sendSuccess(() -> Tr.c("zianutilities.tragaperras.cmd.given", "Tragaperras entregada a %s.", target.getGameProfile().getName()), true);
    return Command.SINGLE_SUCCESS;
  }

  private static int assign(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
    ServerPlayer p = c.getSource().getPlayerOrException();
    BlockPos at = looked(p);
    String id = StringArgumentType.getString(c, "perfil");
    if (at == null || SlotModule.profile(id) == null) {
      c.getSource().sendFailure(Tr.c("zianutilities.tragaperras.cmd.assign_fail", "Mira una tragaperras a menos de 6 bloques y usa un perfil que exista."));
      return 0;
    }
    ((SlotMachineBlockEntity) p.serverLevel().getBlockEntity(at)).setProfile(id);
    SlotModule.LOG.info("[ZIAN-AUDIT] action=slot_assign admin={} pos={} profile={}", p.getUUID(), at, id);
    c.getSource().sendSuccess(() -> Tr.c("zianutilities.tragaperras.cmd.assigned", "Perfil «%s» asignado a la máquina.", id), true);
    return Command.SINGLE_SUCCESS;
  }

  private static int review(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
    ServerPlayer target = EntityArgument.getPlayer(c, "player");
    var open = SlotPrizes.review(target.getUUID());
    if (open.isEmpty()) c.getSource().sendSuccess(() -> Tr.c("zianutilities.tragaperras.cmd.nothing", "%s no tiene tiradas abiertas.", target.getGameProfile().getName()), false);
    for (SlotLedger.Entry e : open)
      c.getSource().sendSuccess(() -> Tr.c("zianutilities.tragaperras.cmd.open", "%s | perfil %s | %s | precio %s x%s | motivo: %s", e.id.toString(), e.profileId, e.phase.name(), e.price.kind() == com.zianblk.zianutilities.core.tragaperras.SlotPrice.Kind.ITEM ? e.price.item() : e.price.currency(), e.price.amount(), e.reason), false);
    return Command.SINGLE_SUCCESS;
  }

  private static int resolve(CommandContext<CommandSourceStack> c, boolean charged) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
    ServerPlayer target = EntityArgument.getPlayer(c, "player");
    try {
      UUID spin = UUID.fromString(StringArgumentType.getString(c, "tirada"));
      SlotPrizes.resolve(target.getUUID(), spin, charged, StringArgumentType.getString(c, "evidencia"), c.getSource().getEntity() == null ? new UUID(0, 0) : c.getSource().getEntity().getUUID());
      c.getSource().sendSuccess(() -> Tr.c("zianutilities.tragaperras.cmd.resolved", "Tirada %s resuelta (%s).", spin.toString(), charged ? Tr.c("zianutilities.tragaperras.cmd.charged", "cobrada") : Tr.c("zianutilities.tragaperras.cmd.not_charged", "no cobrada")), true);
      return Command.SINGLE_SUCCESS;
    } catch (Exception error) {
      c.getSource().sendFailure(Tr.err(error));
      return 0;
    }
  }
}
