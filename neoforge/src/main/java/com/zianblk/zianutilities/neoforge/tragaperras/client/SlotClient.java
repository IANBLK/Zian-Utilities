package com.zianblk.zianutilities.neoforge.tragaperras.client;

import com.zianblk.zianutilities.neoforge.tragaperras.SlotRegistry;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Client only: registers the renderer of the slot machine. Never loaded on a dedicated server. */
public final class SlotClient {
  private SlotClient() {}

  public static void register(IEventBus modBus) {
    modBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> e.registerBlockEntityRenderer(SlotRegistry.ENTITY.get(), SlotRenderer::new));
  }
}
