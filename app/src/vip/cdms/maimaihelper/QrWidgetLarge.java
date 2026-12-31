package vip.cdms.maimaihelper;

/** 3×3 桌面小组件：标题行 + 大尺寸二维码。 */
public class QrWidgetLarge extends QrWidgetProvider {
    @Override
    protected int layoutId() {
        return R.layout.widget_qr_large;
    }
}
