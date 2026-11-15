package net.kdt.pojavlaunch.customcontrols;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class LayoutSanitizer {

    // Maybe add more conditions here later?
    private static boolean isInvalidFormula(String formula) {
        return formula.contains("Infinity") || formula.contains("NaN");
    }

    /**
     * Fill in the values a layout file may omit entirely, so that the rest of the control
     * pipeline (position computing, keycode iteration) never meets a null.
     * @return whether anything had to be repaired
     */
    private static boolean normalizeData(ControlData controlData) {
        boolean repaired = false;
        if(controlData.keycodes == null) {
            controlData.keycodes = new int[]{};
            repaired = true;
        }
        if(controlData.dynamicX == null || controlData.dynamicX.isEmpty()) {
            controlData.dynamicX = "${margin}";
            repaired = true;
        }
        if(controlData.dynamicY == null || controlData.dynamicY.isEmpty()) {
            controlData.dynamicY = "${margin}";
            repaired = true;
        }
        return repaired;
    }

    private static boolean isSaneData(ControlData controlData) {
        float width = controlData.getWidth();
        float height = controlData.getHeight();
        if(!Float.isFinite(width) || !Float.isFinite(height)) return false;
        if(width == 0 || height == 0) return false;
        if(isInvalidFormula(controlData.dynamicX) || isInvalidFormula(controlData.dynamicY)) return false;
        return true;
    }

    /**
     * @return the ControlData carried by this list entry, or null when the entry cannot be
     * rendered at all (null entry, drawer without properties, drawer without a sub-button list).
     */
    private static ControlData getControlData(Object dataEntry) {
        if(dataEntry instanceof ControlData) {
            return (ControlData) dataEntry;
        }else if(dataEntry instanceof ControlDrawerData) {
            ControlDrawerData drawerData = (ControlDrawerData) dataEntry;
            // buttonProperties is final and Gson can still deserialize it as null when the
            // JSON says so; the drawer cannot be built without it.
            if(drawerData.buttonProperties == null) return null;
            return drawerData.properties;
        }else return null;
    }

    private static boolean sanitizeList(List<?> controlDataList) {
        boolean madeChanges = false;
        Iterator<?> iterator = controlDataList.iterator();
        while(iterator.hasNext()) {
            Object entry = iterator.next();
            ControlData controlData = getControlData(entry);
            if(controlData == null) {
                madeChanges = true;
                iterator.remove();
                continue;
            }
            if(normalizeData(controlData)) madeChanges = true;
            if(!isSaneData(controlData)) {
                madeChanges = true;
                iterator.remove();
                continue;
            }
            // Sub-buttons of a drawer are rendered as well, they need to be sane too.
            if(entry instanceof ControlDrawerData &&
                    sanitizeList(((ControlDrawerData) entry).buttonProperties)) madeChanges = true;
        }
        return madeChanges;
    }

    /**
     * Check all buttons in a control layout and ensure they're sane (contain values valid enough
     * to be displayed properly). Removes any buttons deemed not sane.
     * @param controls the original control layout.
     * @return whether the sanitization process made any changes to the layout
     */
    public static boolean sanitizeLayout(CustomControls controls) {
        // A layout file may omit any of those arrays entirely (or contain them as null),
        // in which case Gson leaves the field null. Fill them up so that the rest of the
        // loading code can iterate over them without a null check.
        if(controls.mControlDataList == null) controls.mControlDataList = new ArrayList<>();
        if(controls.mDrawerDataList == null) controls.mDrawerDataList = new ArrayList<>();
        if(controls.mJoystickDataList == null) controls.mJoystickDataList = new ArrayList<>();

        boolean madeChanges = sanitizeList(controls.mControlDataList);
        if(sanitizeList(controls.mDrawerDataList)) madeChanges = true;
        if(sanitizeList(controls.mJoystickDataList)) madeChanges = true;
        return madeChanges;
    }
}
