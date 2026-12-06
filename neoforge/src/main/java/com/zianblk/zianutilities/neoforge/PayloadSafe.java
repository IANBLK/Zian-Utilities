package com.zianblk.zianutilities.neoforge;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Encoder helpers: a bad string or stack in a payload is trimmed or replaced and logged; it never drops the connection. */
public final class PayloadSafe {
  private static final Logger LOG = LoggerFactory.getLogger("ZianUtilities/Payload");

  private PayloadSafe() {}

  /** Same wire format as {@code writeUtf(s, max)}, but a null or too long string is fixed (and logged) instead of throwing. */
  public static void utf(RegistryFriendlyByteBuf b, String s, int max) {
    b.writeUtf(trim(s, max), max);
  }

  public static String trim(String s, int max) {
    if (s == null) return "";
    if (s.length() <= max) return s;
    LOG.warn("[ZIAN-PAYLOAD] action=trim length={} max={} text={}", s.length(), max, s.substring(0, Math.min(max, 40)));
    return s.substring(0, max);
  }

  /** Same wire format as {@code ItemStack.OPTIONAL_STREAM_CODEC.encode}; a stack that cannot be encoded goes out as a barrier. */
  public static void stack(RegistryFriendlyByteBuf b, ItemStack stack) {
    ItemStack safe = stack == null ? ItemStack.EMPTY : stack;
    RegistryFriendlyByteBuf probe = new RegistryFriendlyByteBuf(Unpooled.buffer(), b.registryAccess(), b.getConnectionType());
    try {
      ItemStack.OPTIONAL_STREAM_CODEC.encode(probe, safe);
      b.writeBytes(probe.duplicate());
    } catch (RuntimeException | StackOverflowError error) {
      LOG.error("[ZIAN-PAYLOAD] action=stack_replaced item={} error={}", safe.getItem(), error.toString());
      ItemStack.OPTIONAL_STREAM_CODEC.encode(b, new ItemStack(Items.BARRIER));
    } finally {
      probe.release();
    }
  }
}
