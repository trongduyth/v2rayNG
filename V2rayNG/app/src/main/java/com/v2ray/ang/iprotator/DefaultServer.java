package com.v2ray.ang.iprotator;

import android.content.Context;
import android.text.TextUtils;

import com.v2ray.ang.AppConfig;
import com.v2ray.ang.BuildConfig;
import com.v2ray.ang.core.LauncherManager;
import com.v2ray.ang.dto.entities.ProfileItem;
import com.v2ray.ang.fmt.VlessFmt;
import com.v2ray.ang.handler.AngConfigManager;
import com.v2ray.ang.handler.MmkvManager;
import com.v2ray.ang.util.LogUtil;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Server VLESS mặc định, nhúng lúc build từ GitHub Secret DEFAULT_VLESS.
 * Lần đầu mở app: thêm và chọn server này. Khi một bản build mới mang link khác (anh đổi secret
 * rồi build lại, các máy tự cập nhật app), lần mở app đầu tiên sau cập nhật sẽ thay server mặc định
 * bằng link mới ngay tại chỗ (giữ nguyên GUID) và chọn nó; link không đổi thì không làm gì.
 */
public final class DefaultServer {
    private DefaultServer() {}

    /** SHA-256 of the link last applied, so the same build never touches the server list again. */
    private static final String KEY_APPLIED_HASH = "pref_default_server_hash";
    /** GUID of the profile this class owns. */
    private static final String KEY_GUID = "pref_default_server_guid";

    public static synchronized void ensure(Context ctx) {
        String link = BuildConfig.DEFAULT_VLESS;
        if (TextUtils.isEmpty(link)) return;
        String hash = sha256(link);
        if (hash.equals(MmkvManager.INSTANCE.decodeSettingsString(KEY_APPLIED_HASH))) return;
        try {
            String guid = ownedGuid(ctx);
            boolean hadPrevious = guid != null;
            ProfileItem profile = VlessFmt.INSTANCE.parse(link);
            if (profile != null) {
                // Blank GUID = new profile; an existing GUID is overwritten in place.
                guid = MmkvManager.INSTANCE.encodeServerConfig(guid == null ? "" : guid, profile);
            } else {
                guid = importAndFindNew(link);
            }
            if (guid == null) {
                LogUtil.INSTANCE.w(AppConfig.TAG, "DefaultServer: embedded link could not be imported");
                return;
            }
            MmkvManager.INSTANCE.setSelectServer(guid);
            MmkvManager.INSTANCE.encodeSettings(KEY_GUID, guid);
            MmkvManager.INSTANCE.encodeSettings(KEY_APPLIED_HASH, hash);
            LogUtil.INSTANCE.i(AppConfig.TAG, "DefaultServer: " + (hadPrevious ? "replaced" : "added") + " default server " + guid);
            // A running core keeps the old outbound until restarted; no-op when stopped.
            if (hadPrevious) LauncherManager.INSTANCE.restartService(ctx);
        } catch (Throwable t) {
            LogUtil.INSTANCE.e(AppConfig.TAG, "DefaultServer: failed to apply the embedded server", t);
        }
    }

    /** The default server's GUID when its profile still exists, else null. */
    private static String ownedGuid(Context ctx) {
        String guid = MmkvManager.INSTANCE.decodeSettingsString(KEY_GUID);
        if (!TextUtils.isEmpty(guid) && MmkvManager.INSTANCE.decodeServerConfig(guid) != null) return guid;
        // Builds before remote VLESS updates only kept a "seeded" flag (SharedPreferences
        // "iprotator_seed"); with a single server that one is the seeded default. Remove this
        // fallback once no device runs a build older than the one introducing KEY_GUID.
        boolean legacySeeded = ctx.getSharedPreferences("iprotator_seed", Context.MODE_PRIVATE)
                .getBoolean("seeded_v1", false);
        List<String> all = MmkvManager.INSTANCE.decodeAllServerList();
        if (legacySeeded && all.size() == 1) return all.get(0);
        return null;
    }

    /** Fallback for links VlessFmt cannot parse: generic import, then the GUID that appeared. */
    private static String importAndFindNew(String link) {
        List<String> before = new ArrayList<>(MmkvManager.INSTANCE.decodeAllServerList());
        AngConfigManager.INSTANCE.importBatchConfig(link, "", true);
        for (String g : MmkvManager.INSTANCE.decodeAllServerList()) {
            if (!before.contains(g)) return g;
        }
        return null;
    }

    private static String sha256(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(text.hashCode());
        }
    }
}
