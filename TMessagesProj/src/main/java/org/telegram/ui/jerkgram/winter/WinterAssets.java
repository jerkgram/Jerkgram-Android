package org.telegram.ui.jerkgram.winter;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.SvgHelper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

// JG: Asset reads and rasterisation run on the serial theme queue.
final class WinterAssets {
    private static Bitmap snow, plane;
    private static int planeSide;

    private static InputStream open(String name) throws IOException {
        return ApplicationLoader.applicationContext.getAssets().open("winter/" + name);
    }

    static String read(String name) throws IOException {
        try (InputStream input = open(name);
             InputStream stream = name.endsWith(".tgs") ? new GZIPInputStream(input) : input;
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (bytes.size() + count > 4 * 1024 * 1024) throw new IOException("Oversized winter asset");
                bytes.write(buffer, 0, count);
            }
            return bytes.toString(StandardCharsets.UTF_8.name());
        }
    }

    static Bitmap bitmap(String name, int maxSide) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream stream = open(name)) {
            BitmapFactory.decodeStream(stream, null, options);
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (options.outWidth / options.inSampleSize >= 2 * maxSide) options.inSampleSize *= 2;
        try (InputStream stream = open(name)) {
            Bitmap result = BitmapFactory.decodeStream(stream, null, options);
            if (result == null) throw new IOException("Invalid winter image " + name);
            result.setDensity(Bitmap.DENSITY_NONE);
            return result;
        }
    }

    static Bitmap snow() throws IOException {
        if (snow == null) snow = bitmap("SGSnowflake.png", 128);
        return snow;
    }

    static Bitmap plane(int side) throws IOException {
        if (plane != null && planeSide == side) return plane;
        String svg = read("Plane.svg");
        int start = svg.indexOf(" d=\"") + 4;
        int end = svg.indexOf('"', start);
        if (start < 4 || end <= start) throw new IOException("Invalid winter silhouette");
        Path path = SvgHelper.doPath(svg.substring(start, end));
        Bitmap bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        bitmap.setDensity(Bitmap.DENSITY_NONE);
        Canvas canvas = new Canvas(bitmap);
        float scale = side * 889f / (1024 * 413);
        canvas.translate(side * .5f - 512.5f * scale, side * .5f - 530.5f * scale);
        canvas.scale(scale, scale);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);
        canvas.drawPath(path, paint);
        planeSide = side;
        return plane = bitmap;
    }
}
