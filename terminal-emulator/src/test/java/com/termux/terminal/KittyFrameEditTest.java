package com.termux.terminal;

import java.util.Arrays;
import junit.framework.TestCase;

public class KittyFrameEditTest extends TestCase {
    public void testRgbaReplacementPreservesAlphaAndOutsideRectangle() {
        byte[] destination = new byte[24];
        Arrays.fill(destination, (byte) 85);
        byte[] source = {1, 2, 3, 0, 4, 5, 6, (byte) 255};
        int[] colors = KittyFrameEdit.apply(destination, 32, 3, source, 32, 1, 1, 2, 1, true);
        assertTrue(Arrays.equals(new int[]{0x00010203, 0xff040506}, colors));
        assertTrue(Arrays.equals(new byte[]{85,85,85,85,85,85,85,85,85,85,85,85,
            85,85,85,85,1,2,3,0,4,5,6,(byte)255}, destination));
        assertTrue(Arrays.equals(new byte[]{1,2,3,0,4,5,6,(byte)255}, source));
    }

    public void testRgbReplacementAcrossRows() {
        byte[] destination = new byte[12];
        byte[] source = {18, 52, 86, (byte) 128, (byte) 192, (byte) 255};
        int[] colors = KittyFrameEdit.apply(destination, 24, 2, source, 24, 1, 0, 1, 2, true);
        assertTrue(Arrays.equals(new int[]{0xff123456, 0xff80c0ff}, colors));
        assertTrue(Arrays.equals(new byte[]{0,0,0,18,52,86,0,0,0,(byte)128,(byte)192,(byte)255}, destination));
    }
}
