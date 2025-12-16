package com.example.autocompress;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;

@Mod("autocompress")
public class AutoCompress {
    public AutoCompress() {
        MinecraftForge.EVENT_BUS.register(new EventHandler());
    }
}
