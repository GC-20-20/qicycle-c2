package com.example.c2monitor.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import com.example.c2monitor.R;
import com.example.c2monitor.data.RideRepository;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 把导出内容写成 App 私有目录下的真实文件，并通过系统分享意图打开。 */
public final class RideExporter {
    private RideExporter() {}

    public static void exportCsv(Context context, RideRepository repo, long rideId) {
        List<RideRepository.CsvSample> samples = repo.getCsvSamples(rideId);
        if (samples.isEmpty()) {
            android.widget.Toast.makeText(context, context.getString(R.string.export_no_samples), android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        List<CsvWriter.Row> rows = new ArrayList<>();
        for (RideRepository.CsvSample s : samples)
            rows.add(new CsvWriter.Row(s.tMs, s.speedKmh, s.source, s.lat, s.lng,
                    s.batteryPct, s.pulseRaw, s.moving));
        share(context, "ride_" + rideId + ".csv", CsvWriter.build(rows), "text/csv");
    }

    public static void exportGpx(Context context, RideRepository repo, long rideId, long startMs) {
        List<GpxWriter.Point> pts = new ArrayList<>();
        for (RideRepository.GpxTrackPoint p : repo.getTrackWithTime(rideId))
            pts.add(new GpxWriter.Point(p.lat, p.lng, p.tMs));
        String name = "C2 ride " + new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(startMs));
        share(context, "ride_" + rideId + ".gpx", GpxWriter.build(name, pts), "application/gpx+xml");
    }

    private static void share(Context context, String fileName, String content, String mime) {
        try {
            File dir = new File(context.getExternalFilesDir(null), "exports");
            if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("mkdir failed");
            File file = new File(dir, fileName);
            FileOutputStream out = new FileOutputStream(file, false);
            try { out.write(content.getBytes(StandardCharsets.UTF_8)); }
            finally { out.close(); }

            Uri uri = ExportFileProvider.uriFor(file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(mime);
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.export_share, fileName)));
            android.widget.Toast.makeText(context,
                    context.getString(R.string.export_saved, file.getAbsolutePath()), android.widget.Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            android.widget.Toast.makeText(context,
                    context.getString(R.string.export_failed, e.getMessage()), android.widget.Toast.LENGTH_SHORT).show();
        }
    }
}
