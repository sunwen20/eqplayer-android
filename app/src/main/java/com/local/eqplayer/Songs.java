package com.local.eqplayer;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import java.util.ArrayList;
import java.util.List;

public class Songs {

    public static class Item {
        public String title;
        public String artist;
        public Uri uri;
        public int durationMs;
    }

    public static List<Item> load(Context ctx) {
        List<Item> out = new ArrayList<>();
        String[] cols = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION
        };
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    cols,
                    MediaStore.Audio.Media.IS_MUSIC + "!=0",
                    null,
                    MediaStore.Audio.Media.TITLE + " ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    Item it = new Item();
                    long id = c.getLong(0);
                    it.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                    it.title = c.getString(1) == null ? "(无标题)" : c.getString(1);
                    it.artist = c.getString(2) == null ? "未知" : c.getString(2);
                    it.durationMs = (int) c.getLong(3);
                    out.add(it);
                }
            }
        } catch (Exception e) {
            // 没有权限或媒体库异常，交给上层处理
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return out;
    }
}
