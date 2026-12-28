package local.battle.companion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads official Pokémon artwork from PokéAPI sprites with two-level caching
 * (in-memory LRU + persistent app cache directory) so Battle History displays
 * crisp Pokémon images rapidly and works offline once cached.
 */
final class PokemonSprites {
    private static final String ARTWORK_URL =
        "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/other/official-artwork/%d.png";
    private static final String FALLBACK_SPRITE_URL =
        "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/%d.png";

    private static final LruCache<String, Bitmap> MEMORY = new LruCache<>(96);
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> IN_FLIGHT = Collections.synchronizedSet(new HashSet<>());

    private PokemonSprites() {}

    static void load(Context context, Dex dex, String speciesName, int accentColor, ImageView target) {
        if (speciesName == null || speciesName.isEmpty()) {
            target.setImageDrawable(UiTheme.pokeballIcon(context, 28, accentColor));
            return;
        }
        int dexId = dex == null ? -1 : dex.dexIdOf(speciesName);
        if (dexId <= 0) {
            target.setImageDrawable(UiTheme.pokeballIcon(context, 28, accentColor));
            return;
        }
        String cacheKey = String.valueOf(dexId);
        target.setTag(cacheKey);
        Bitmap cached = MEMORY.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        // Clean Pokéball placeholder while fetching from disk or PokéAPI
        target.setImageDrawable(UiTheme.pokeballIcon(context, 24, accentColor));

        File cacheDir = new File(context.getCacheDir(), "poke_sprites");
        File diskFile = new File(cacheDir, dexId + ".png");

        POOL.execute(() -> {
            Bitmap bmp = null;
            if (diskFile.exists() && diskFile.length() > 100) {
                bmp = decodeScaled(diskFile);
            }
            if (bmp == null && IN_FLIGHT.add(cacheKey)) {
                try {
                    if (!cacheDir.exists()) cacheDir.mkdirs();
                    if (download(String.format(ARTWORK_URL, dexId), diskFile)
                        || download(String.format(FALLBACK_SPRITE_URL, dexId), diskFile)) {
                        bmp = decodeScaled(diskFile);
                    }
                } finally {
                    IN_FLIGHT.remove(cacheKey);
                }
            } else if (bmp == null) {
                // Another request is downloading the same sprite; retry brief disk read.
                try { Thread.sleep(250); } catch (InterruptedException ignored) {}
                if (diskFile.exists() && diskFile.length() > 100) bmp = decodeScaled(diskFile);
            }
            if (bmp != null) {
                MEMORY.put(cacheKey, bmp);
                final Bitmap finalBmp = bmp;
                MAIN.post(() -> {
                    if (cacheKey.equals(target.getTag())) {
                        target.setImageBitmap(finalBmp);
                    }
                });
            }
        });
    }

    private static boolean download(String urlStr, File dest) {
        HttpURLConnection conn = null;
        File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(4500);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            if (conn.getResponseCode() != 200) return false;
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            if (tmp.length() > 100) {
                if (dest.exists()) dest.delete();
                return tmp.renameTo(dest);
            }
            return false;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (tmp.exists()) tmp.delete();
            if (conn != null) conn.disconnect();
        }
    }

    private static Bitmap decodeScaled(File file) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            int sample = 1;
            int maxDim = Math.max(opts.outWidth, opts.outHeight);
            while (maxDim / sample > 180) sample *= 2;
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Exception ignored) {
            return null;
        }
    }
}
