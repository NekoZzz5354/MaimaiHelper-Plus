package vip.cdms.maimaihelper;

import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * 控制中心磁贴：点一下展开应用并立刻去服务端取二维码。
 * 仅在 Android 7.0（API 24）及以上可用，低版本系统不会绑定该服务。
 */
public class QrTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return;
        }
        Tile tile = getQsTile();
        if (tile != null) {
            tile.setLabel(getString(R.string.tile_label));
            tile.setState(Tile.STATE_INACTIVE);
            tile.updateTile();
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        intent.putExtra(MainActivity.EXTRA_FROM_TILE, true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            startActivityAndCollapse(intent);
        } else {
            startActivity(intent);
        }
    }
}
