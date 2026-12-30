package com.itamio.snowaccumulation.fabric;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;

public final class SnowAccumulationConfig {
    private static final Path CONFIG_DIR = Paths.get("config", "snowaccumulation");
    private static final Path CONFIG_FILE = CONFIG_DIR.resolve("config.txt");
    private static final int CURRENT_CONFIG_VERSION = 5;
    private static final int DEFAULT_MAX_SNOW_HEIGHT = 16;
    private static final int DEFAULT_CHUNK_RADIUS = 8;
    private static final int DEFAULT_ACCUMULATION_SPEED = 20;
    private static final int DEFAULT_BLOCKS_PER_CHUNK = 1;
    private static final int DEFAULT_CHUNKS_PER_TICK = 1;

    private static int maxSnowHeight = DEFAULT_MAX_SNOW_HEIGHT;
    private static int chunkRadius = DEFAULT_CHUNK_RADIUS;
    private static int accumulationSpeed = DEFAULT_ACCUMULATION_SPEED;
    private static int blocksPerChunk = DEFAULT_BLOCKS_PER_CHUNK;
    private static int chunksPerTick = DEFAULT_CHUNKS_PER_TICK;
    private static boolean debug = false;
    private static int configVersion = 0;
    private static FileTime lastModifiedTime;

    private SnowAccumulationConfig() {
    }

    public static synchronized void load() {
        try {
            Files.createDirectories(CONFIG_DIR);
            if (!Files.exists(CONFIG_FILE)) {
                writeDefaultConfig();
            }

            FileTime currentModifiedTime = Files.getLastModifiedTime(CONFIG_FILE);
            if (lastModifiedTime != null && lastModifiedTime.equals(currentModifiedTime)) {
                return;
            }

            lastModifiedTime = currentModifiedTime;
            maxSnowHeight = DEFAULT_MAX_SNOW_HEIGHT;
            chunkRadius = DEFAULT_CHUNK_RADIUS;
            accumulationSpeed = DEFAULT_ACCUMULATION_SPEED;
            blocksPerChunk = DEFAULT_BLOCKS_PER_CHUNK;
            chunksPerTick = DEFAULT_CHUNKS_PER_TICK;
            debug = false;
            configVersion = 0;

            try (BufferedReader reader = Files.newBufferedReader(CONFIG_FILE)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    applyLine(line.trim());
                }
            }

            boolean oldInertDefaults = accumulationSpeed == 20 && blocksPerChunk == 1 && chunksPerTick == 1;
            boolean oldTunedDefaults = accumulationSpeed == 4 && blocksPerChunk == 8 && chunksPerTick == 4;
            boolean old413Defaults = accumulationSpeed == 1 && blocksPerChunk == 1 && chunksPerTick == 28;
            boolean old414Defaults = accumulationSpeed == 1 && blocksPerChunk == 1 && chunksPerTick == 8;
            if (configVersion < CURRENT_CONFIG_VERSION
                    && (oldInertDefaults || oldTunedDefaults || old413Defaults || old414Defaults ||
                    (accumulationSpeed == DEFAULT_ACCUMULATION_SPEED
                            && blocksPerChunk == DEFAULT_BLOCKS_PER_CHUNK
                            && chunksPerTick == DEFAULT_CHUNKS_PER_TICK))) {
                writeDefaultConfig(maxSnowHeight, DEFAULT_CHUNK_RADIUS, debug);
                lastModifiedTime = Files.getLastModifiedTime(CONFIG_FILE);
                System.out.println("[Snow Accumulation] Migrated legacy default rate config ("
                        + (oldInertDefaults ? "20/1/1" : oldTunedDefaults ? "4/8/4"
                            : old413Defaults ? "1/1/28" : old414Defaults ? "1/1/8" : "20/1/1") + " -> "
                        + DEFAULT_ACCUMULATION_SPEED + "/" + DEFAULT_BLOCKS_PER_CHUNK + "/"
                        + DEFAULT_CHUNKS_PER_TICK + ", chunkRadius=" + DEFAULT_CHUNK_RADIUS + ").");
            }

            System.out.println("[Snow Accumulation] Config reloaded from " + CONFIG_FILE
                    + " effectiveRate=" + String.format("%.4f", getEffectiveAttemptsPerTick())
                    + " attempts/tick (speed=" + accumulationSpeed
                    + ", blocksPerChunk=" + blocksPerChunk
                    + ", chunksPerTick=" + chunksPerTick
                    + ", chunkRadius=" + chunkRadius + ").");
        } catch (IOException exception) {
            System.err.println("[Snow Accumulation] Failed to load config: " + exception.getMessage());
        }
    }

    public static synchronized void reloadIfChanged() {
        try {
            if (!Files.exists(CONFIG_FILE)) {
                load();
                return;
            }
            FileTime currentModifiedTime = Files.getLastModifiedTime(CONFIG_FILE);
            if (lastModifiedTime == null || !lastModifiedTime.equals(currentModifiedTime)) {
                load();
            }
        } catch (IOException exception) {
            System.err.println("[Snow Accumulation] Failed checking config timestamp: " + exception.getMessage());
        }
    }

    public static synchronized int getMaxSnowHeight() {
        return maxSnowHeight;
    }

    public static synchronized int getChunkRadius() {
        return chunkRadius;
    }

    public static synchronized int getAccumulationSpeed() {
        return accumulationSpeed;
    }

    public static synchronized int getBlocksPerChunk() {
        return blocksPerChunk;
    }

    public static synchronized int getChunksPerTick() {
        return chunksPerTick;
    }

    /** Single-column increment attempts per server tick, paced fractionally. */
    public static synchronized double getEffectiveAttemptsPerTick() {
        return (double) blocksPerChunk * (double) chunksPerTick / (double) accumulationSpeed;
    }

    public static synchronized boolean isDebug() {
        return debug;
    }

    private static void writeDefaultConfig() throws IOException {
        writeDefaultConfig(DEFAULT_MAX_SNOW_HEIGHT, DEFAULT_CHUNK_RADIUS, false);
    }

    private static void writeDefaultConfig(int maxHeight, int radius, boolean debugFlag) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(CONFIG_FILE)) {
            writer.write("# Snow Accumulation configuration\n");
            writer.write("# Uses Minecraft's own snow ticking; this mod only raises the layer cap.\n");
            writer.write("# maxSnowHeight: effective 1-8 via vanilla snowAccumulationHeight on 1.19.3+;\n");
            writer.write("# on older versions, existing vanilla snow layers grow up to maxSnowHeight.\n");
            writer.write("# Values reload automatically while the server is running.\n");
            writer.write("# Default 20/1/1 = 0.05 single-column layer increments per tick = 1 layer/second\n");
            writer.write("# in total across all loaded chunks; set blocksPerChunk=2 for ~2 layers/second.\n");
            writer.write("# maxSnowHeight counts snow layers; 8 layers equals one full block.\n");
            writer.write("configVersion=" + CURRENT_CONFIG_VERSION + "\n");
            writer.write("maxSnowHeight=" + maxHeight + "\n");
            writer.write("# Radius in chunks around a random overworld player.\n");
            writer.write("chunkRadius=" + radius + "\n");
            writer.write("# Divisor of the single-column attempt rate (higher = slower).\n");
            writer.write("accumulationSpeed=" + DEFAULT_ACCUMULATION_SPEED + "\n");
            writer.write("# Rate multiplier: random columns sampled per chosen chunk.\n");
            writer.write("blocksPerChunk=" + DEFAULT_BLOCKS_PER_CHUNK + "\n");
            writer.write("# Rate multiplier: attempts are paced one column at a time.\n");
            writer.write("chunksPerTick=" + DEFAULT_CHUNKS_PER_TICK + "\n");
            writer.write("# Log every sampled column with its heightmap/temperature values.\n");
            writer.write("debug=" + debugFlag + "\n");
        }
    }

    private static void applyLine(String line) {
        if (line.isEmpty() || line.startsWith("#") || !line.contains("=")) {
            return;
        }

        String[] parts = line.split("=", 2);
        String key = parts[0].trim();
        String value = parts[1].trim();

        if ("configVersion".equals(key)) {
            configVersion = parseIntOrZero(value);
            return;
        }

        if ("debug".equals(key)) {
            debug = Boolean.parseBoolean(value);
            return;
        }

        try {
            int parsed = Integer.parseInt(value);
            if ("maxSnowHeight".equals(key)) {
                maxSnowHeight = clamp(parsed, 1, 512);
            } else if ("chunkRadius".equals(key)) {
                chunkRadius = clamp(parsed, 1, 32);
            } else if ("accumulationSpeed".equals(key)) {
                accumulationSpeed = clamp(parsed, 1, 1200);
            } else if ("blocksPerChunk".equals(key)) {
                blocksPerChunk = clamp(parsed, 1, 256);
            } else if ("chunksPerTick".equals(key)) {
                chunksPerTick = clamp(parsed, 1, 64);
            }
        } catch (NumberFormatException exception) {
            System.err.println("[Snow Accumulation] Ignoring invalid config line: " + line);
        }
    }

    private static int parseIntOrZero(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }
}
