package com.example.autocompress;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraftforge.client.event.ScreenshotEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.FileImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;

public class EventHandler {

    private static final long MAX_SIZE = 10 * 1024 * 1024; // 10MB

    @SubscribeEvent
    public void onScreenshot(ScreenshotEvent event) {
        NativeImage originalImage = event.getImage();
        File screenshotDir = new File(Minecraft.getInstance().gameDirectory, "screenshots");
        if (!screenshotDir.exists()) {
            screenshotDir.mkdirs();
        }

        // Generate filename
        String date = new SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new Date());
        File outputFile = uniqueFile(screenshotDir, date);

        try {
            // Cancel the event so vanilla doesn't save the huge PNG
            event.setCanceled(true);

            // Notify user that processing started
            event.setResultMessage(Component.literal("Compressing screenshot..."));

            // Convert NativeImage to BufferedImage (RGB) on main thread
            // NativeImage is usually RGBA/ABGR.
            int width = originalImage.getWidth();
            int height = originalImage.getHeight();
            BufferedImage rgbImage = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);

            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int rgba = originalImage.getPixelRGBA(x, y);
                    // NativeImage getPixelRGBA typically returns ABGR (red is lowest byte) on
                    // Little Endian
                    // We need to convert to ARGB or RGB for BufferedImage
                    // 0xAABBGGRR -> 0xAARRGGBB
                    int alpha = (rgba >> 24) & 0xFF;
                    int blue = (rgba >> 16) & 0xFF;
                    int green = (rgba >> 8) & 0xFF;
                    int red = (rgba) & 0xFF;

                    int newCol = (red << 16) | (green << 8) | blue;
                    rgbImage.setRGB(x, y, newCol);
                }
            }

            new Thread(() -> {
                try {
                    // Compress and save
                    boolean saved = compressAndSave(rgbImage, outputFile);

                    Minecraft.getInstance().execute(() -> {
                        if (saved) {
                            Component message = Component
                                    .literal("Saved compressed screenshot: " + outputFile.getName())
                                    .withStyle(Style.EMPTY
                                            .withUnderlined(true)
                                            .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE,
                                                    outputFile.getAbsolutePath())));
                            Minecraft.getInstance().gui.getChat().addMessage(message);
                        } else {
                            Minecraft.getInstance().gui.getChat()
                                    .addMessage(Component.literal("Failed to compress screenshot under 10MB."));
                        }
                    });
                } catch (Exception e) {
                    e.printStackTrace();
                    Minecraft.getInstance().execute(() -> {
                        Minecraft.getInstance().gui.getChat()
                                .addMessage(Component.literal("Error saving screenshot: " + e.getMessage()));
                    });
                }
            }, "Screenshot Compressor").start();

        } catch (Exception e) {
            e.printStackTrace();
            event.setResultMessage(Component.literal("Error saving screenshot: " + e.getMessage()));
        }
    }

    private File uniqueFile(File dir, String name) {
        File file = new File(dir, name + ".jpg");
        int i = 1;
        while (file.exists()) {
            file = new File(dir, name + "_" + (i++) + ".jpg");
        }
        return file;
    }

    private boolean compressAndSave(BufferedImage image, File file) throws IOException {
        float quality = 0.9f;
        BufferedImage currentImage = image;

        // Try reducing quality first
        while (quality >= 0.1f) {
            long size = getCompressedSize(currentImage, quality);
            if (size < MAX_SIZE) {
                saveJpg(currentImage, file, quality);
                return true;
            }
            quality -= 0.1f;
        }

        // If still too big, start scaling down
        quality = 0.5f; // Reset quality to reasonable mid-ground
        double scale = 0.9;

        // Safety break
        while (scale > 0.1) {
            int newWidth = (int) (image.getWidth() * scale);
            int newHeight = (int) (image.getHeight() * scale);
            // Use generic scaling provided by Graphics2D
            BufferedImage scaled = new BufferedImage(newWidth, newHeight, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = scaled.createGraphics();
            // Use bilinear or bicubic for better quality if possible, but default is fast
            // and okay for screenshots
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, 0, 0, newWidth, newHeight, null);
            g.dispose();

            long size = getCompressedSize(scaled, quality);
            if (size < MAX_SIZE) {
                saveJpg(scaled, file, quality);
                return true;
            }
            scale -= 0.1;
        }

        return false;
    }

    private long getCompressedSize(BufferedImage image, float quality) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream mcios = new MemoryCacheImageOutputStream(baos)) {
            writeJpg(image, mcios, quality);
        }
        return baos.size();
    }

    private void saveJpg(BufferedImage image, File file, float quality) throws IOException {
        try (FileImageOutputStream fios = new FileImageOutputStream(file)) {
            writeJpg(image, fios, quality);
        }
    }

    private void writeJpg(BufferedImage image, javax.imageio.stream.ImageOutputStream out, float quality)
            throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext())
            throw new IllegalStateException("No JPG writer found");
        ImageWriter writer = writers.next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(quality);
        writer.setOutput(out);
        writer.write(null, new IIOImage(image, null, null), param);
        writer.dispose();
    }
}
