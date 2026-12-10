package com.syaru.ae2craftingoptimizer.client;

import net.minecraft.network.chat.Component;

/** AE2's screen text slots, set by id from the screen's style. */
public interface ScreenTextAccess {
    void aco$setTextContent(String id, Component content);
}
