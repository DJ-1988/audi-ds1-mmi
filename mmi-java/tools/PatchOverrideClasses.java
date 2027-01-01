import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Hashtable;

/**
 * Deterministic Java .class bytecode patcher for override.jar classes:
 *  1) de/audi/tghu/hmi/view/d4/nx/g.class:
 *     c()Z and d()Z -> iconst_1; ireturn
 *  2) de/audi/tghu/hmi/view/d4/SoftKeyWidgetD4.class:
 *     - isVerifiedSetupMmiSoftKey()Z -> bipush -99 (preserves 100% factory Setup MMI)
 *     - keyPressed: kc==11 no longer exits Gauges; listenEvent match routes kc 9..12 to nx/e.b(I)Z
 *  3) de/audi/tghu/hmi/view/d4/nx/m.class:
 *     aX()I -> iconst_1 (OEM factory MMI architecture = 1 -> aY() returns true everywhere)
 *     ba()Z -> both branches iconst_1 (stock Audi factory volume bar)
 *  4) de/audi/tghu/hmi/view/d4/WizardWidgetD4.class:
 *     Replaces OEM Main Menu "Audi connect" label + tooltip with "DS1 Gauges" via nx/e.a(AbstractScreenFactory, int),
 *     routes keyPressed ChoiceModelGUI.itemSelected through nx/e.a(ChoiceModelGUI, int, int),
 *     and ensures kc==11 (Top-Right Settings softkey) does not exit Gauges.
 *  5) de/audi/tghu/hmi/view/PartialPopupWidget.class:
 *     preemptNocturneOverlays() -> invokes nx/e.c(Object)V so touch/radio preset popups dismiss immediately while Gauges is open.
 */
public final class PatchOverrideClasses {
    public static void main(String[] args) throws Exception {
        if (args.length != 5) {
            System.err.println("Usage: PatchOverrideClasses <g.class> <SoftKeyWidgetD4.class> <m.class> <WizardWidgetD4.class> <PartialPopupWidget.class>");
            System.exit(1);
        }
        patchNxG(new File(args[0]));
        patchSoftKey(new File(args[1]));
        patchNxM(new File(args[2]));
        patchWizardWidgetD4(new File(args[3]));
        patchPartialPopupWidget(new File(args[4]));
        System.out.println("PATCHED_OVERRIDE_CLASSES_OK");
    }

    private static void patchNxG(File file) throws Exception {
        byte[] data = readAll(file);
        Hashtable cp = new Hashtable();
        int methodsOffset = skipToMethods(data, cp);
        DataReader r = new DataReader(data, methodsOffset);
        int count = r.u2();
        int patched = 0;
        for (int i = 0; i < count; i++) {
            r.u2();
            String name = (String) cp.get(new Integer(r.u2()));
            String desc = (String) cp.get(new Integer(r.u2()));
            int attrs = r.u2();
            for (int a = 0; a < attrs; a++) {
                String attrName = (String) cp.get(new Integer(r.u2()));
                int attrLen = r.s4();
                int attrStart = r.pos;
                if ("Code".equals(attrName) && ("c".equals(name) || "d".equals(name)) && "()Z".equals(desc)) {
                    int codeLen = readInt(data, attrStart + 4);
                    int codeStart = attrStart + 8;
                    if (codeLen == 2 && (data[codeStart] == 0x03 || data[codeStart] == 0x04) && data[codeStart + 1] == (byte) 0xAC) {
                        data[codeStart] = 0x04;
                        patched++;
                    } else {
                        throw new IllegalStateException("Unexpected bytecode in nx/g." + name);
                    }
                }
                r.pos = attrStart + attrLen;
            }
        }
        if (patched != 2) throw new IllegalStateException("Expected 2 patched methods in nx/g, got " + patched);
        writeAll(file, data);
    }

    private static void patchSoftKey(File file) throws Exception {
        ClassFileCp cf = new ClassFileCp(file);
        int nxEClassIdx = cf.findClassRef("de/audi/tghu/hmi/view/d4/nx/e");
        int idxCornerKeyMethod = cf.appendMethodRef(nxEClassIdx, "b", "(I)Z");
        int idxConsumeKeyMethod = cf.appendMethodRef(nxEClassIdx, "a", "(Ljava/lang/Object;)Z");
        int idxReleaseCheckMethod = cf.appendMethodRef(nxEClassIdx, "a", "(Ljava/lang/Object;I)Z");

        DataReader r = cf.methodsReader();
        int count = r.u2();
        boolean patchedSetup = false;
        boolean patchedKeyPressed = false;
        boolean patchedKeyReleased = false;
        for (int i = 0; i < count; i++) {
            r.u2();
            String name = (String) cf.cp.get(new Integer(r.u2()));
            String desc = (String) cf.cp.get(new Integer(r.u2()));
            int attrs = r.u2();
            for (int a = 0; a < attrs; a++) {
                String attrName = (String) cf.cp.get(new Integer(r.u2()));
                int attrLen = r.s4();
                int attrStart = r.pos;
                if ("Code".equals(attrName) && "isVerifiedSetupMmiSoftKey".equals(name) && "()Z".equals(desc)) {
                    int codeStart = attrStart + 8;
                    if (cf.tail[codeStart] == 0x2A
                            && cf.tail[codeStart + 1] == (byte) 0xB4
                            && cf.tail[codeStart + 4] == 0x10
                            && (cf.tail[codeStart + 5] == 0x0B || cf.tail[codeStart + 5] == (byte) 0x9D)
                            && cf.tail[codeStart + 6] == (byte) 0x9F) {
                        cf.tail[codeStart + 5] = (byte) 0x9D;
                        patchedSetup = true;
                    } else {
                        throw new IllegalStateException("Unexpected bytecode in SoftKeyWidgetD4.isVerifiedSetupMmiSoftKey");
                    }
                } else if ("Code".equals(attrName) && "keyPressed".equals(name) && "(Lde/audi/atip/hmi/event/KeyEvent;)V".equals(desc)) {
                    int codeStart = attrStart + 8;
                    if (cf.tail[codeStart + 48] != 0x1C || cf.tail[codeStart + 49] != 0x10
                            || (cf.tail[codeStart + 50] != 11 && cf.tail[codeStart + 50] != 15)
                            || cf.tail[codeStart + 51] != (byte) 0xA0) {
                        throw new IllegalStateException("Unexpected bytecode at SoftKeyWidgetD4.keyPressed:48");
                    }
                    cf.tail[codeStart + 50] = 15; // kc==11 (Top-Right Settings softkey) no longer treated as Back

                    int cpPos = codeStart + 111;
                    if (cf.tail[cpPos] != 0x2A || cf.tail[cpPos + 1] != (byte) 0xB4
                            || cf.tail[cpPos + 4] != (byte) 0xB8 || cf.tail[cpPos + 7] != (byte) 0x99) {
                        throw new IllegalStateException("Unexpected bytecode at SoftKeyWidgetD4.keyPressed:111");
                    }
                    int oldMIdx = ((cf.tail[cpPos + 5] & 0xFF) << 8) | (cf.tail[cpPos + 6] & 0xFF);
                    String mCls = (String) cf.cp.get(new Integer(cf.classRefToUtf[cf.methodRefToCls[oldMIdx]]));
                    String mMeth = (String) cf.cp.get(new Integer(cf.natToName[cf.methodRefToNat[oldMIdx]]));
                    if (!"de/audi/tghu/hmi/view/d4/nx/e".equals(mCls) || !"c".equals(mMeth)) {
                        throw new IllegalStateException("Expected nx/e.c at SoftKeyWidgetD4.keyPressed:115, got " + mCls + "." + mMeth);
                    }
                    // Replace 7-byte [aload_0; getfield terminalKey; invokestatic nx/e.c] with [iload_2; invokestatic nx/e.b(I)Z; nop x3]
                    cf.tail[cpPos] = 0x1C; // iload_2 (kc)
                    cf.tail[cpPos + 1] = (byte) 0xB8; // invokestatic nx/e.b:(I)Z
                    cf.tail[cpPos + 2] = (byte) ((idxCornerKeyMethod >> 8) & 0xFF);
                    cf.tail[cpPos + 3] = (byte) (idxCornerKeyMethod & 0xFF);
                    cf.tail[cpPos + 4] = 0x00;
                    cf.tail[cpPos + 5] = 0x00;
                    cf.tail[cpPos + 6] = 0x00;

                    int kpConsumePos = codeStart + 131;
                    if (cf.tail[codeStart + 130] != (byte) 0xB1 || cf.tail[kpConsumePos] != 0x2A
                            || cf.tail[kpConsumePos + 1] != (byte) 0xB4 || cf.tail[kpConsumePos + 4] != (byte) 0xB8) {
                        throw new IllegalStateException("Unexpected bytecode at SoftKeyWidgetD4.keyPressed:131");
                    }
                    int oldConsumeIdx = ((cf.tail[kpConsumePos + 5] & 0xFF) << 8) | (cf.tail[kpConsumePos + 6] & 0xFF);
                    String cCls = (String) cf.cp.get(new Integer(cf.classRefToUtf[cf.methodRefToCls[oldConsumeIdx]]));
                    String cMeth = (String) cf.cp.get(new Integer(cf.natToName[cf.methodRefToNat[oldConsumeIdx]]));
                    if (!"de/audi/tghu/hmi/view/d4/nx/e".equals(cCls) || !"b".equals(cMeth)) {
                        throw new IllegalStateException("Expected nx/e.b at SoftKeyWidgetD4.keyPressed:135, got " + cCls + "." + cMeth);
                    }
                    // Replace 7-byte [aload_0; getfield terminalKey; invokestatic nx/e.b] with [aload_1; invokestatic nx/e.a(Object)Z; ifne -5 (-> 130: return)]
                    cf.tail[kpConsumePos] = 0x2B; // aload_1 (KeyEvent)
                    cf.tail[kpConsumePos + 1] = (byte) 0xB8;
                    cf.tail[kpConsumePos + 2] = (byte) ((idxConsumeKeyMethod >> 8) & 0xFF);
                    cf.tail[kpConsumePos + 3] = (byte) (idxConsumeKeyMethod & 0xFF);
                    cf.tail[kpConsumePos + 4] = (byte) 0x9A; // ifne
                    cf.tail[kpConsumePos + 5] = (byte) 0xFF; // -5 (135 - 5 = 130)
                    cf.tail[kpConsumePos + 6] = (byte) 0xFB;
                    patchedKeyPressed = true;
                } else if ("Code".equals(attrName) && "keyReleased".equals(name) && "(Lde/audi/atip/hmi/event/KeyEvent;)V".equals(desc)) {
                    int codeStart = attrStart + 8;
                    int relPos = codeStart + 75;
                    if (cf.tail[relPos] == 0x2B && cf.tail[relPos + 1] == 0x2A
                            && cf.tail[relPos + 2] == (byte) 0xB4 && cf.tail[relPos + 5] == (byte) 0xB8) {
                        cf.tail[relPos + 6] = (byte) ((idxReleaseCheckMethod >> 8) & 0xFF);
                        cf.tail[relPos + 7] = (byte) (idxReleaseCheckMethod & 0xFF);
                        patchedKeyReleased = true;
                    } else {
                        if (cf.tail[relPos] != 0x1C || cf.tail[relPos + 1] != 0x2A
                                || cf.tail[relPos + 2] != (byte) 0xB4 || cf.tail[relPos + 5] != (byte) 0x9F
                                || cf.tail[relPos + 22] != (byte) 0xA0 || cf.tail[relPos + 24] != 0x08) {
                            throw new IllegalStateException("Unexpected bytecode at SoftKeyWidgetD4.keyReleased:75");
                        }
                        int lf0 = cf.tail[relPos + 3];
                        int lf1 = cf.tail[relPos + 4];
                        cf.tail[relPos] = 0x2B; // aload_1 (KeyEvent)
                        cf.tail[relPos + 1] = 0x2A; // aload_0
                        cf.tail[relPos + 2] = (byte) 0xB4; // getfield listenEvent
                        cf.tail[relPos + 3] = (byte) lf0;
                        cf.tail[relPos + 4] = (byte) lf1;
                        cf.tail[relPos + 5] = (byte) 0xB8; // invokestatic nx/e.a:(Ljava/lang/Object;I)Z
                        cf.tail[relPos + 6] = (byte) ((idxReleaseCheckMethod >> 8) & 0xFF);
                        cf.tail[relPos + 7] = (byte) (idxReleaseCheckMethod & 0xFF);
                        cf.tail[relPos + 8] = (byte) 0x99; // ifeq -> 105 (83 + 22 = 105)
                        cf.tail[relPos + 9] = 0x00;
                        cf.tail[relPos + 10] = 22;
                        for (int k = 11; k < 25; k++) cf.tail[relPos + k] = 0x00; // nop
                        patchedKeyReleased = true;
                    }
                }
                r.pos = attrStart + attrLen;
            }
        }
        if (!patchedSetup || !patchedKeyPressed || !patchedKeyReleased) {
            throw new IllegalStateException("SoftKeyWidgetD4 patch mismatch: setup=" + patchedSetup + " kp=" + patchedKeyPressed + " kr=" + patchedKeyReleased);
        }
        cf.writePatched(file);
    }

    private static void patchNxM(File file) throws Exception {
        byte[] data = readAll(file);
        Hashtable cp = new Hashtable();
        int methodsOffset = skipToMethods(data, cp);
        DataReader r = new DataReader(data, methodsOffset);
        int count = r.u2();
        boolean didAX = false;
        boolean didBA = false;
        for (int i = 0; i < count; i++) {
            r.u2();
            String name = (String) cp.get(new Integer(r.u2()));
            String desc = (String) cp.get(new Integer(r.u2()));
            int attrs = r.u2();
            for (int a = 0; a < attrs; a++) {
                String attrName = (String) cp.get(new Integer(r.u2()));
                int attrLen = r.s4();
                int attrStart = r.pos;
                if ("Code".equals(attrName) && "aX".equals(name) && "()I".equals(desc)) {
                    int codeStart = attrStart + 8;
                    if (data[codeStart] == (byte) 0xB8 && (data[codeStart + 3] == 0x03 || data[codeStart + 3] == 0x04) && data[codeStart + 4] == (byte) 0xAC) {
                        data[codeStart + 3] = 0x04;
                        didAX = true;
                    } else {
                        throw new IllegalStateException("Unexpected bytecode in nx/m.aX()I");
                    }
                } else if ("Code".equals(attrName) && "ba".equals(name) && "()Z".equals(desc)) {
                    int codeStart = attrStart + 8;
                    if (data[codeStart] == (byte) 0xB8 && data[codeStart + 11] == 0x04
                            && (data[codeStart + 15] == 0x03 || data[codeStart + 15] == 0x04)
                            && data[codeStart + 16] == (byte) 0xAC) {
                        data[codeStart + 15] = 0x04;
                        didBA = true;
                    } else {
                        throw new IllegalStateException("Unexpected bytecode in nx/m.ba()Z");
                    }
                }
                r.pos = attrStart + attrLen;
            }
        }
        if (!didAX || !didBA) throw new IllegalStateException("Missing aX/ba in nx/m: aX=" + didAX + " ba=" + didBA);
        writeAll(file, data);
    }

    private static void patchWizardWidgetD4(File file) throws Exception {
        byte[] orig = readAll(file);
        DataReader r0 = new DataReader(orig, 0);
        if (r0.s4() != 0xCAFEBABE) throw new IOException("Invalid class magic");
        r0.u2(); r0.u2();
        int origCpCount = r0.u2();
        int cpStart = r0.pos;
        Hashtable cp = new Hashtable();
        int[] classRefToUtf = new int[origCpCount + 16];
        int[] methodRefToCls = new int[origCpCount + 16];
        int[] methodRefToNat = new int[origCpCount + 16];
        int[] natToName = new int[origCpCount + 16];
        int[] natToDesc = new int[origCpCount + 16];

        for (int i = 1; i < origCpCount; i++) {
            int tag = r0.u1();
            switch (tag) {
                case 1: {
                    int len = r0.u2();
                    cp.put(new Integer(i), new String(orig, r0.pos, len, "UTF-8"));
                    r0.pos += len;
                    break;
                }
                case 7: classRefToUtf[i] = r0.u2(); break;
                case 8: case 16: r0.pos += 2; break;
                case 15: r0.pos += 3; break;
                case 9: case 10: case 11:
                    methodRefToCls[i] = r0.u2();
                    methodRefToNat[i] = r0.u2();
                    break;
                case 12:
                    natToName[i] = r0.u2();
                    natToDesc[i] = r0.u2();
                    break;
                case 3: case 4: case 18: r0.pos += 4; break;
                case 5: case 6: r0.pos += 8; i++; break;
                default: throw new IOException("Unknown CP tag " + tag);
            }
        }
        int cpEnd = r0.pos;

        // Locate existing ConstantPool index for de/audi/tghu/hmi/view/d4/nx/e class
        int nxEClassIdx = -1;
        for (int i = 1; i < origCpCount; i++) {
            if (classRefToUtf[i] > 0 && "de/audi/tghu/hmi/view/d4/nx/e".equals(cp.get(new Integer(classRefToUtf[i])))) {
                nxEClassIdx = i;
                break;
            }
        }
        if (nxEClassIdx < 0) throw new IllegalStateException("nx/e class not in WizardWidgetD4 CP");

        // Append new CP entries after origCpCount:
        //  +0:  Utf8 "a"
        //  +1:  Utf8 "(Lde/audi/atip/hmi/view/AbstractScreenFactory;I)Ljava/lang/String;"
        //  +2:  NameAndType(+0, +1)
        //  +3:  Methodref(nxEClassIdx, +2)
        //  +4:  Utf8 "(Lde/audi/atip/hmi/modelaccess/ChoiceModelGUI;II)V"
        //  +5:  NameAndType(+0, +4)
        //  +6:  Methodref(nxEClassIdx, +5)
        //  +7:  Utf8 "f"
        //  +8:  Utf8 "(Ljava/lang/Object;)Z"
        //  +9:  NameAndType(+7, +8)
        //  +10: Methodref(nxEClassIdx, +9)
        //  +11: Utf8 "g"
        //  +12: Utf8 "(Lde/audi/tghu/hmi/view/HMITerminalImpl;I)V"
        //  +13: NameAndType(+11, +12)
        //  +14: Methodref(nxEClassIdx, +13)
        ByteArrayOutputStream cpExtra = new ByteArrayOutputStream();
        DataOutputStream cpOut = new DataOutputStream(cpExtra);
        int idxUtfName = origCpCount;
        int idxUtfFilterDesc = origCpCount + 1;
        int idxNatFilter = origCpCount + 2;
        int idxFilterMethod = origCpCount + 3;
        int idxUtfSelectDesc = origCpCount + 4;
        int idxNatSelect = origCpCount + 5;
        int idxSelectMethod = origCpCount + 6;
        int idxUtfF = origCpCount + 7;
        int idxUtfFDesc = origCpCount + 8;
        int idxNatF = origCpCount + 9;
        int idxEnterCheckMethod = origCpCount + 10;
        int idxUtfG = origCpCount + 11;
        int idxUtfGDesc = origCpCount + 12;
        int idxNatG = origCpCount + 13;
        int idxRenderSyncMethod = origCpCount + 14;
        int idxUtfB = origCpCount + 15;
        int idxUtfBDesc = origCpCount + 16;
        int idxNatB = origCpCount + 17;
        int idxEnabledCheckMethod = origCpCount + 18;
        int idxUtfConsumeDesc = origCpCount + 19;
        int idxNatConsume = origCpCount + 20;
        int idxKeyConsumeMethod = origCpCount + 21;
        int idxUtfJ = origCpCount + 22;
        int idxUtfVoidDesc = origCpCount + 23;
        int idxNatJ = origCpCount + 24;
        int idxWizDetachMethod = origCpCount + 25;
        int newCpCount = origCpCount + 26;

        cpOut.writeByte(1); cpOut.writeUTF("a");
        cpOut.writeByte(1); cpOut.writeUTF("(Lde/audi/atip/hmi/view/AbstractScreenFactory;I)Ljava/lang/String;");
        cpOut.writeByte(12); cpOut.writeShort(idxUtfName); cpOut.writeShort(idxUtfFilterDesc);
        cpOut.writeByte(10); cpOut.writeShort(nxEClassIdx); cpOut.writeShort(idxNatFilter);

        cpOut.writeByte(1); cpOut.writeUTF("(Lde/audi/atip/hmi/modelaccess/ChoiceModelGUI;II)V");
        cpOut.writeByte(12); cpOut.writeShort(idxUtfName); cpOut.writeShort(idxUtfSelectDesc);
        cpOut.writeByte(10); cpOut.writeShort(nxEClassIdx); cpOut.writeShort(idxNatSelect);

        cpOut.writeByte(1); cpOut.writeUTF("f");
        cpOut.writeByte(1); cpOut.writeUTF("(Ljava/lang/Object;)Z");
        cpOut.writeByte(12); cpOut.writeShort(idxUtfF); cpOut.writeShort(idxUtfFDesc);
        cpOut.writeByte(10); cpOut.writeShort(nxEClassIdx); cpOut.writeShort(idxNatF);

        cpOut.writeByte(1); cpOut.writeUTF("g");
        cpOut.writeByte(1); cpOut.writeUTF("(Lde/audi/tghu/hmi/view/HMITerminalImpl;I)V");
        cpOut.writeByte(12); cpOut.writeShort(idxUtfG); cpOut.writeShort(idxUtfGDesc);
        cpOut.writeByte(10); cpOut.writeShort(nxEClassIdx); cpOut.writeShort(idxNatG);

        cpOut.writeByte(1); cpOut.writeUTF("b");
        cpOut.writeByte(1); cpOut.writeUTF("(Ljava/lang/Object;I)Z");
        cpOut.writeByte(12); cpOut.writeShort(idxUtfB); cpOut.writeShort(idxUtfBDesc);
        cpOut.writeByte(10); cpOut.writeShort(nxEClassIdx); cpOut.writeShort(idxNatB);

        cpOut.writeByte(1); cpOut.writeUTF("(Ljava/lang/Object;)Z");
        cpOut.writeByte(12); cpOut.writeShort(idxUtfName); cpOut.writeShort(idxUtfConsumeDesc);
        cpOut.writeByte(10); cpOut.writeShort(nxEClassIdx); cpOut.writeShort(idxNatConsume);

        cpOut.writeByte(1); cpOut.writeUTF("j");
        cpOut.writeByte(1); cpOut.writeUTF("()V");
        cpOut.writeByte(12); cpOut.writeShort(idxUtfJ); cpOut.writeShort(idxUtfVoidDesc);
        cpOut.writeByte(10); cpOut.writeShort(nxEClassIdx); cpOut.writeShort(idxNatJ);
        cpOut.flush();

        // Patch methods in tail slice (cpEnd .. end)
        byte[] tail = new byte[orig.length - cpEnd];
        System.arraycopy(orig, cpEnd, tail, 0, tail.length);
        DataReader rt = new DataReader(tail, 0);
        rt.u2(); rt.u2(); rt.u2(); // access, this, super
        int ifCount = rt.u2();
        rt.pos += ifCount * 2;
        int fieldCount = rt.u2();
        for (int f = 0; f < fieldCount; f++) {
            rt.pos += 6;
            int attrs = rt.u2();
            for (int a = 0; a < attrs; a++) { rt.u2(); int len = rt.s4(); rt.pos += len; }
        }
        int mCount = rt.u2();
        int getTextPatches = 0;
        boolean selectPatched = false;
        boolean enterInterceptPatched = false;
        boolean wheelDirPatched = false;
        boolean renderSyncPatched = false;
        boolean selectedBubbleDisabled = false;
        boolean labelEnablePatched = false;
        boolean focusEnablePatched = false;
        boolean keyConsumePatched = false;
        int wizDetachPatched = 0;
        for (int m = 0; m < mCount; m++) {
            rt.u2();
            String mName = (String) cp.get(new Integer(rt.u2()));
            String mDesc = (String) cp.get(new Integer(rt.u2()));
            int attrs = rt.u2();
            for (int a = 0; a < attrs; a++) {
                String attrName = (String) cp.get(new Integer(rt.u2()));
                int attrLen = rt.s4();
                int attrStart = rt.pos;
                if ("Code".equals(attrName)) {
                    int codeStart = attrStart + 8;
                    if ("getItemLabel".equals(mName) && "(I)Ljava/lang/String;".equals(mDesc)) {
                        patchVirtualGetText(tail, codeStart + 37, cp, methodRefToCls, methodRefToNat, classRefToUtf, natToName, idxFilterMethod);
                        getTextPatches++;
                    } else if ("oemRenderLabels".equals(mName) && "(Lde/audi/tghu/hmi/view/RedrawContext;)V".equals(mDesc)) {
                        // Replace this.buttons[slot].isEnabled() at 195..204 with nx/e.b(this, slot) so DS1 Gauges never dims grey
                        int ep = codeStart + 195;
                        if (tail[ep] != 0x2A || tail[ep + 1] != (byte) 0xB4
                                || tail[ep + 4] != 0x15 || tail[ep + 5] != 0x06 || tail[ep + 6] != 0x32
                                || tail[ep + 7] != (byte) 0xB6 || tail[ep + 10] != (byte) 0x9A) {
                            throw new IllegalStateException("Unexpected bytecode at oemRenderLabels:195");
                        }
                        int enIdx = ((tail[ep + 8] & 0xFF) << 8) | (tail[ep + 9] & 0xFF);
                        String enMeth = (String) cp.get(new Integer(natToName[methodRefToNat[enIdx]]));
                        if (!"isEnabled".equals(enMeth)) {
                            throw new IllegalStateException("Expected isEnabled at 202, got " + enMeth);
                        }
                        tail[ep] = 0x2A; // aload_0
                        tail[ep + 1] = 0x15; // iload
                        tail[ep + 2] = 0x06; // slot (local 6)
                        tail[ep + 3] = (byte) 0xB8; // invokestatic nx/e.b(Object, I)Z
                        tail[ep + 4] = (byte) ((idxEnabledCheckMethod >> 8) & 0xFF);
                        tail[ep + 5] = (byte) (idxEnabledCheckMethod & 0xFF);
                        for (int k = 6; k < 10; k++) tail[ep + k] = 0x00; // nop
                        labelEnablePatched = true;

                        patchVirtualGetText(tail, codeStart + 279, cp, methodRefToCls, methodRefToNat, classRefToUtf, natToName, idxFilterMethod);
                        getTextPatches++;

                        // Also replace buttons[slot].isEnabled() at 523..532 with nx/e.b(this, slot) so focused DS1 Gauges never dims grey
                        int fp523 = codeStart + 523;
                        if (tail[fp523] != 0x2A || tail[fp523 + 1] != (byte) 0xB4
                                || tail[fp523 + 4] != 0x15 || tail[fp523 + 5] != 0x06 || tail[fp523 + 6] != 0x32
                                || tail[fp523 + 7] != (byte) 0xB6 || tail[fp523 + 10] != (byte) 0x99) {
                            throw new IllegalStateException("Unexpected bytecode at oemRenderLabels:523");
                        }
                        int feIdx = ((tail[fp523 + 8] & 0xFF) << 8) | (tail[fp523 + 9] & 0xFF);
                        String feMeth = (String) cp.get(new Integer(natToName[methodRefToNat[feIdx]]));
                        if (!"isEnabled".equals(feMeth)) {
                            throw new IllegalStateException("Expected isEnabled at 530, got " + feMeth);
                        }
                        tail[fp523] = 0x2A; // aload_0
                        tail[fp523 + 1] = 0x15; // iload
                        tail[fp523 + 2] = 0x06; // slot (local 6)
                        tail[fp523 + 3] = (byte) 0xB8; // invokestatic nx/e.b(Object, I)Z
                        tail[fp523 + 4] = (byte) ((idxEnabledCheckMethod >> 8) & 0xFF);
                        tail[fp523 + 5] = (byte) (idxEnabledCheckMethod & 0xFF);
                        for (int k = 6; k < 10; k++) tail[fp523 + k] = 0x00; // nop
                        focusEnablePatched = true;
                    } else if ("oemRenderTooltipBubble".equals(mName) && "(Lde/audi/tghu/hmi/view/RedrawContext;)V".equals(mDesc)) {
                        patchVirtualGetText(tail, codeStart + 78, cp, methodRefToCls, methodRefToNat, classRefToUtf, natToName, idxFilterMethod);
                        getTextPatches++;
                    } else if ("keyPressed".equals(mName) && "(Lde/audi/atip/hmi/event/KeyEvent;)V".equals(mDesc)) {
                        // Prevent kc==11 (Top-Right Settings softkey) from exiting Gauges
                        int kp11 = codeStart + 73;
                        if (tail[kp11] != 0x1C || tail[kp11 + 1] != 0x10
                                || (tail[kp11 + 2] != 11 && tail[kp11 + 2] != 15)
                                || tail[kp11 + 3] != (byte) 0xA0) {
                            throw new IllegalStateException("Unexpected bytecode at WizardWidgetD4.keyPressed:73");
                        }
                        tail[kp11 + 2] = 15;

                        // Replace 7-byte [aload_0; getfield terminalKey; invokestatic nx/e.b] at 94..100 with [aload_1; invokestatic nx/e.a(Object)Z; ifne -5 (-> 93: return)]
                        int kc94 = codeStart + 94;
                        if (tail[codeStart + 93] != (byte) 0xB1 || tail[kc94] != 0x2A
                                || tail[kc94 + 1] != (byte) 0xB4 || tail[kc94 + 4] != (byte) 0xB8) {
                            throw new IllegalStateException("Unexpected bytecode at WizardWidgetD4.keyPressed:94");
                        }
                        int oldKcIdx = ((tail[kc94 + 5] & 0xFF) << 8) | (tail[kc94 + 6] & 0xFF);
                        String kcCls = (String) cp.get(new Integer(classRefToUtf[methodRefToCls[oldKcIdx]]));
                        String kcMeth = (String) cp.get(new Integer(natToName[methodRefToNat[oldKcIdx]]));
                        if (!"de/audi/tghu/hmi/view/d4/nx/e".equals(kcCls) || !"b".equals(kcMeth)) {
                            throw new IllegalStateException("Expected nx/e.b at WizardWidgetD4.keyPressed:98, got " + kcCls + "." + kcMeth);
                        }
                        tail[kc94] = 0x2B; // aload_1
                        tail[kc94 + 1] = (byte) 0xB8;
                        tail[kc94 + 2] = (byte) ((idxKeyConsumeMethod >> 8) & 0xFF);
                        tail[kc94 + 3] = (byte) (idxKeyConsumeMethod & 0xFF);
                        tail[kc94 + 4] = (byte) 0x9A; // ifne
                        tail[kc94 + 5] = (byte) 0xFF; // -5 (98 - 5 = 93)
                        tail[kc94 + 6] = (byte) 0xFB;
                        keyConsumePatched = true;

                        // Intercept Enter on Main Menu "DS1 Gauges" BEFORE choiceModelTrigger != 0 check at 624
                        int ep = codeStart + 575;
                        if (tail[ep] != 0x2A || tail[ep + 1] != (byte) 0xB4 || tail[ep + 4] != (byte) 0x99
                                || tail[ep + 7] != 0x2A || tail[ep + 8] != (byte) 0xB7 || tail[ep + 11] != (byte) 0x99) {
                            throw new IllegalStateException("Unexpected bytecode at keyPressed:575");
                        }
                        tail[ep] = 0x2A; // aload_0
                        tail[ep + 1] = (byte) 0xB8; // invokestatic nx/e.f(Object)Z
                        tail[ep + 2] = (byte) ((idxEnterCheckMethod >> 8) & 0xFF);
                        tail[ep + 3] = (byte) (idxEnterCheckMethod & 0xFF);
                        tail[ep + 4] = (byte) 0x99; // ifeq +33 -> offset 612 (579 + 33 = 612)
                        tail[ep + 5] = 0x00;
                        tail[ep + 6] = 33;
                        for (int k = 7; k < 14; k++) tail[ep + k] = 0x00; // nop
                        enterInterceptPatched = true;

                        int pos = codeStart + 717;
                        if (tail[pos] != (byte) 0xB9) throw new IllegalStateException("Expected invokeinterface at keyPressed:717");
                        int oldIdx = ((tail[pos + 1] & 0xFF) << 8) | (tail[pos + 2] & 0xFF);
                        String mRefName = (String) cp.get(new Integer(natToName[methodRefToNat[oldIdx]]));
                        if (!"itemSelected".equals(mRefName)) {
                            throw new IllegalStateException("Expected ChoiceModelGUI.itemSelected at 717, got " + mRefName);
                        }
                        tail[pos] = (byte) 0xB8; // invokestatic
                        tail[pos + 1] = (byte) ((idxSelectMethod >> 8) & 0xFF);
                        tail[pos + 2] = (byte) (idxSelectMethod & 0xFF);
                        tail[pos + 3] = 0x00; // nop
                        tail[pos + 4] = 0x00; // nop
                        selectPatched = true;
                    } else if ("keyTurned".equals(mName) && "(Lde/audi/atip/hmi/event/WheelButtonEvent;)V".equals(mDesc)) {
                        // Invert OEM wheel direction so CW turn moves selection CW on the Audi OEM carousel
                        int wp = codeStart + 554;
                        if (tail[wp] != 0x2A || tail[wp + 1] != 0x2B || tail[wp + 2] != (byte) 0xB6
                                || tail[wp + 5] != 0x03 || tail[wp + 6] != (byte) 0xB8) {
                            throw new IllegalStateException("Unexpected bytecode at keyTurned:554");
                        }
                        int oldDirIdx = ((tail[wp + 7] & 0xFF) << 8) | (tail[wp + 8] & 0xFF);
                        String dRefName = (String) cp.get(new Integer(natToName[methodRefToNat[oldDirIdx]]));
                        if (!"getAdjustedRotationalDirection".equals(dRefName)) {
                            throw new IllegalStateException("Expected getAdjustedRotationalDirection at 560, got " + dRefName);
                        }
                        tail[wp + 5] = 0x04; // iconst_1 (invert = true)
                        wheelDirPatched = true;
                    } else if ("render".equals(mName) && "(Lde/audi/tghu/hmi/view/RedrawContext;)V".equals(mDesc)) {
                        int rp = codeStart + 91;
                        if (tail[rp] != (byte) 0xB8) throw new IllegalStateException("Expected invokestatic at render:91");
                        int oldRIdx = ((tail[rp + 1] & 0xFF) << 8) | (tail[rp + 2] & 0xFF);
                        String rCls = (String) cp.get(new Integer(classRefToUtf[methodRefToCls[oldRIdx]]));
                        String rMeth = (String) cp.get(new Integer(natToName[methodRefToNat[oldRIdx]]));
                        if (!"de/audi/tghu/hmi/view/d4/nx/f".equals(rCls) || !"a".equals(rMeth)) {
                            throw new IllegalStateException("Expected nx/f.a at render:91, got " + rCls + "." + rMeth);
                        }
                        tail[rp + 1] = (byte) ((idxRenderSyncMethod >> 8) & 0xFF);
                        tail[rp + 2] = (byte) (idxRenderSyncMethod & 0xFF);
                        renderSyncPatched = true;
                    } else if ("enterAndRenderOemFactory".equals(mName) && "(Lde/audi/tghu/hmi/view/RedrawContext;)V".equals(mDesc)) {
                        // Disable oemRenderSelectedBubble() call at 201..215 (removes persistent wire border around "Car")
                        int bp = codeStart + 201;
                        if (tail[bp] != 0x2A || tail[bp + 1] != (byte) 0xB4
                                || tail[bp + 4] != 0x10 || tail[bp + 5] != 0x07 || tail[bp + 6] != 0x33
                                || tail[bp + 7] != (byte) 0x99 || tail[bp + 8] != 0x00 || tail[bp + 9] != 0x08
                                || tail[bp + 10] != 0x2A || tail[bp + 11] != 0x2B || tail[bp + 12] != (byte) 0xB7
                                || tail[bp + 15] != (byte) 0xB1) {
                            throw new IllegalStateException("Unexpected bytecode at enterAndRenderOemFactory:201");
                        }
                        int sbIdx = ((tail[bp + 13] & 0xFF) << 8) | (tail[bp + 14] & 0xFF);
                        String sbMeth = (String) cp.get(new Integer(natToName[methodRefToNat[sbIdx]]));
                        if (!"oemRenderSelectedBubble".equals(sbMeth)) {
                            throw new IllegalStateException("Expected oemRenderSelectedBubble at 213, got " + sbMeth);
                        }
                        for (int k = 0; k < 15; k++) tail[bp + k] = 0x00; // nop
                        selectedBubbleDisabled = true;
                    } else if ("disconnecting".equals(mName) && "()V".equals(mDesc)) {
                        // Suspend overlay via nx/e.j()V instead of destroying it when Parking/etc. temporarily hides Main Menu
                        int dp = codeStart + 48;
                        if (tail[dp] != (byte) 0xB8) {
                            throw new IllegalStateException("Expected invokestatic at disconnecting:48");
                        }
                        int oldDIdx = ((tail[dp + 1] & 0xFF) << 8) | (tail[dp + 2] & 0xFF);
                        String dCls = (String) cp.get(new Integer(classRefToUtf[methodRefToCls[oldDIdx]]));
                        String dMeth = (String) cp.get(new Integer(natToName[methodRefToNat[oldDIdx]]));
                        if (!"de/audi/tghu/hmi/view/d4/nx/e".equals(dCls) || !"b".equals(dMeth)) {
                            throw new IllegalStateException("Expected nx/e.b at disconnecting:48, got " + dCls + "." + dMeth);
                        }
                        tail[dp + 1] = (byte) ((idxWizDetachMethod >> 8) & 0xFF);
                        tail[dp + 2] = (byte) (idxWizDetachMethod & 0xFF);
                        wizDetachPatched++;
                    } else if ("syncAttachedState".equals(mName) && "()V".equals(mDesc)) {
                        // Offscreen branch (offset 82): suspend via nx/e.j()V instead of closing, so Parking exit returns to Gauges
                        int sp1 = codeStart + 82;
                        if (tail[sp1] != (byte) 0xB8) {
                            throw new IllegalStateException("Expected invokestatic at syncAttachedState:82");
                        }
                        int oldS1 = ((tail[sp1 + 1] & 0xFF) << 8) | (tail[sp1 + 2] & 0xFF);
                        String s1Cls = (String) cp.get(new Integer(classRefToUtf[methodRefToCls[oldS1]]));
                        String s1Meth = (String) cp.get(new Integer(natToName[methodRefToNat[oldS1]]));
                        if (!"de/audi/tghu/hmi/view/d4/nx/e".equals(s1Cls) || !"b".equals(s1Meth)) {
                            throw new IllegalStateException("Expected nx/e.b at syncAttachedState:82, got " + s1Cls + "." + s1Meth);
                        }
                        tail[sp1 + 1] = (byte) ((idxWizDetachMethod >> 8) & 0xFF);
                        tail[sp1 + 2] = (byte) (idxWizDetachMethod & 0xFF);
                        wizDetachPatched++;

                        // Onscreen factory-theme branch (offset 135): nop out forced close while WizardWidgetD4 is visible & onscreen
                        int sp2 = codeStart + 135;
                        if (tail[sp2] != (byte) 0xB8) {
                            throw new IllegalStateException("Expected invokestatic at syncAttachedState:135");
                        }
                        int oldS2 = ((tail[sp2 + 1] & 0xFF) << 8) | (tail[sp2 + 2] & 0xFF);
                        String s2Cls = (String) cp.get(new Integer(classRefToUtf[methodRefToCls[oldS2]]));
                        String s2Meth = (String) cp.get(new Integer(natToName[methodRefToNat[oldS2]]));
                        if (!"de/audi/tghu/hmi/view/d4/nx/e".equals(s2Cls) || !"b".equals(s2Meth)) {
                            throw new IllegalStateException("Expected nx/e.b at syncAttachedState:135, got " + s2Cls + "." + s2Meth);
                        }
                        tail[sp2] = 0x00;
                        tail[sp2 + 1] = 0x00;
                        tail[sp2 + 2] = 0x00;
                        wizDetachPatched++;
                    }
                }
                rt.pos = attrStart + attrLen;
            }
        }
        if (getTextPatches != 3 || !selectPatched || !enterInterceptPatched || !wheelDirPatched
                || !renderSyncPatched || !selectedBubbleDisabled || !labelEnablePatched
                || !focusEnablePatched || !keyConsumePatched || wizDetachPatched != 3) {
            throw new IllegalStateException("WizardWidgetD4 patch mismatch: getText=" + getTextPatches
                    + " select=" + selectPatched + " enter=" + enterInterceptPatched
                    + " wheel=" + wheelDirPatched + " renderSync=" + renderSyncPatched
                    + " selBubble=" + selectedBubbleDisabled + " lblEn=" + labelEnablePatched
                    + " focusEn=" + focusEnablePatched + " keyConsume=" + keyConsumePatched
                    + " wizDetach=" + wizDetachPatched);
        }

        // Assemble new classfile
        ByteArrayOutputStream out = new ByteArrayOutputStream(orig.length + 256);
        out.write(orig, 0, cpStart - 2);
        out.write((newCpCount >> 8) & 0xFF);
        out.write(newCpCount & 0xFF);
        out.write(orig, cpStart, cpEnd - cpStart);
        byte[] extraBytes = cpExtra.toByteArray();
        out.write(extraBytes, 0, extraBytes.length);
        out.write(tail, 0, tail.length);
        writeAll(file, out.toByteArray());
    }

    private static void patchPartialPopupWidget(File file) throws Exception {
        ClassFileCp cf = new ClassFileCp(file);
        int nxEClassIdx = cf.findClassRef("de/audi/tghu/hmi/view/d4/nx/e");
        int idxDismissMethod = cf.appendMethodRef(nxEClassIdx, "c", "(Ljava/lang/Object;)V");
        int idxBlockShowMethod = cf.appendMethodRef(nxEClassIdx, "h", "(Ljava/lang/Object;)Z");

        DataReader rt = cf.methodsReader();
        int mCount = rt.u2();
        boolean patchedPreempt = false;
        int showAttrStart = -1;
        int showAttrLen = -1;
        for (int m = 0; m < mCount; m++) {
            rt.u2();
            String mName = (String) cf.cp.get(new Integer(rt.u2()));
            String mDesc = (String) cf.cp.get(new Integer(rt.u2()));
            int attrs = rt.u2();
            for (int a = 0; a < attrs; a++) {
                String attrName = (String) cf.cp.get(new Integer(rt.u2()));
                int attrLen = rt.s4();
                int attrStart = rt.pos;
                if ("Code".equals(attrName) && "preemptNocturneOverlays".equals(mName) && "()V".equals(mDesc)) {
                    int p = attrStart + 8 + 39;
                    if (cf.tail[p] != (byte) 0xB8 || cf.tail[p + 3] != (byte) 0xB8 || cf.tail[p + 6] != (byte) 0xA7) {
                        throw new IllegalStateException("Unexpected bytecode at PartialPopupWidget.preemptNocturneOverlays:39");
                    }
                    // Replace 6-byte [invokestatic v.b; invokestatic f.a] with [aload_0; invokestatic nx/e.c(Object)V; nop; nop]
                    cf.tail[p] = 0x2A; // aload_0
                    cf.tail[p + 1] = (byte) 0xB8; // invokestatic nx/e.c:(Ljava/lang/Object;)V
                    cf.tail[p + 2] = (byte) ((idxDismissMethod >> 8) & 0xFF);
                    cf.tail[p + 3] = (byte) (idxDismissMethod & 0xFF);
                    cf.tail[p + 4] = 0x00;
                    cf.tail[p + 5] = 0x00;
                    patchedPreempt = true;
                } else if ("Code".equals(attrName) && "show".equals(mName) && "(I)I".equals(mDesc)) {
                    showAttrStart = attrStart;
                    showAttrLen = attrLen;
                }
                rt.pos = attrStart + attrLen;
            }
        }
        if (!patchedPreempt || showAttrStart < 0) {
            throw new IllegalStateException("PartialPopupWidget patch mismatch: preempt=" + patchedPreempt + " show=" + showAttrStart);
        }

        // Prepend 9-byte guard BEFORE super.show(int):
        //   0: aload_0
        //   1: invokestatic nx/e.h:(Ljava/lang/Object;)Z
        //   4: ifeq +5 (-> 9: original offset 0)
        //   7: iconst_2
        //   8: ireturn
        int oldCodeLen = readInt(cf.tail, showAttrStart + 4);
        int codeStart = showAttrStart + 8;
        if (cf.tail[codeStart] != 0x2A || cf.tail[codeStart + 1] != 0x1B || cf.tail[codeStart + 2] != (byte) 0xB7
                || cf.tail[codeStart + 5] != 0x05 || cf.tail[codeStart + 6] != (byte) 0xA0
                || cf.tail[codeStart + 9] != 0x05 || cf.tail[codeStart + 10] != (byte) 0xAC) {
            throw new IllegalStateException("Unexpected bytecode at PartialPopupWidget.show(I)I:0");
        }
        int exPos = codeStart + oldCodeLen;
        DataReader exR = new DataReader(cf.tail, exPos);
        int exCount = exR.u2();
        for (int e = 0; e < exCount; e++) {
            int p = exR.pos;
            writeU2(cf.tail, p, exR.u2() + 9);     // start_pc
            writeU2(cf.tail, p + 2, exR.u2() + 9); // end_pc
            writeU2(cf.tail, p + 4, exR.u2() + 9); // handler_pc
            exR.u2();                              // catch_type
        }
        int subPos = exR.pos;
        DataReader subR = new DataReader(cf.tail, subPos);
        int subCount = subR.u2();
        for (int sa = 0; sa < subCount; sa++) {
            String saName = (String) cf.cp.get(new Integer(subR.u2()));
            int saLen = subR.s4();
            int saStart = subR.pos;
            if ("LineNumberTable".equals(saName)) {
                int lntCount = subR.u2();
                for (int l = 0; l < lntCount; l++) {
                    writeU2(cf.tail, subR.pos, subR.u2() + 9);
                    subR.u2();
                }
            } else if ("LocalVariableTable".equals(saName) || "LocalVariableTypeTable".equals(saName)) {
                int lvtCount = subR.u2();
                for (int l = 0; l < lvtCount; l++) {
                    writeU2(cf.tail, subR.pos, subR.u2() + 9);
                    subR.pos += 8;
                }
            } else {
                throw new IllegalStateException("Unsupported Code sub-attribute in PartialPopupWidget.show: " + saName);
            }
            subR.pos = saStart + saLen;
        }
        // Update Code attribute_length and code_length by +9
        writeS4(cf.tail, showAttrStart - 4, showAttrLen + 9);
        writeS4(cf.tail, showAttrStart + 4, oldCodeLen + 9);

        byte[] newTail = new byte[cf.tail.length + 9];
        System.arraycopy(cf.tail, 0, newTail, 0, codeStart);
        newTail[codeStart] = 0x2A; // aload_0
        newTail[codeStart + 1] = (byte) 0xB8; // invokestatic nx/e.h:(Ljava/lang/Object;)Z
        newTail[codeStart + 2] = (byte) ((idxBlockShowMethod >> 8) & 0xFF);
        newTail[codeStart + 3] = (byte) (idxBlockShowMethod & 0xFF);
        newTail[codeStart + 4] = (byte) 0x99; // ifeq +5 -> codeStart + 9
        newTail[codeStart + 5] = 0x00;
        newTail[codeStart + 6] = 0x05;
        newTail[codeStart + 7] = 0x05; // iconst_2
        newTail[codeStart + 8] = (byte) 0xAC; // ireturn
        System.arraycopy(cf.tail, codeStart, newTail, codeStart + 9, cf.tail.length - codeStart);
        cf.tail = newTail;
        cf.writePatched(file);
    }

    private static final class ClassFileCp {
        final byte[] orig;
        final int cpStart;
        final int cpEnd;
        final Hashtable cp = new Hashtable();
        final int[] classRefToUtf;
        final int[] methodRefToCls;
        final int[] methodRefToNat;
        final int[] natToName;
        final int[] natToDesc;
        final ByteArrayOutputStream cpExtra = new ByteArrayOutputStream();
        final DataOutputStream cpOut = new DataOutputStream(cpExtra);
        int newCpCount;
        byte[] tail;

        ClassFileCp(File file) throws IOException {
            orig = readAll(file);
            DataReader r0 = new DataReader(orig, 0);
            if (r0.s4() != 0xCAFEBABE) throw new IOException("Invalid class magic: " + file.getName());
            r0.u2(); r0.u2();
            int origCpCount = r0.u2();
            newCpCount = origCpCount;
            cpStart = r0.pos;
            classRefToUtf = new int[origCpCount + 16];
            methodRefToCls = new int[origCpCount + 16];
            methodRefToNat = new int[origCpCount + 16];
            natToName = new int[origCpCount + 16];
            natToDesc = new int[origCpCount + 16];
            for (int i = 1; i < origCpCount; i++) {
                int tag = r0.u1();
                switch (tag) {
                    case 1: {
                        int len = r0.u2();
                        cp.put(new Integer(i), new String(orig, r0.pos, len, "UTF-8"));
                        r0.pos += len;
                        break;
                    }
                    case 7: classRefToUtf[i] = r0.u2(); break;
                    case 8: case 16: r0.pos += 2; break;
                    case 15: r0.pos += 3; break;
                    case 9: case 10: case 11:
                        methodRefToCls[i] = r0.u2();
                        methodRefToNat[i] = r0.u2();
                        break;
                    case 12:
                        natToName[i] = r0.u2();
                        natToDesc[i] = r0.u2();
                        break;
                    case 3: case 4: case 18: r0.pos += 4; break;
                    case 5: case 6: r0.pos += 8; i++; break;
                    default: throw new IOException("Unknown CP tag " + tag);
                }
            }
            cpEnd = r0.pos;
            tail = new byte[orig.length - cpEnd];
            System.arraycopy(orig, cpEnd, tail, 0, tail.length);
        }

        int findClassRef(String internalName) {
            for (int i = 1; i < classRefToUtf.length; i++) {
                if (classRefToUtf[i] > 0 && internalName.equals(cp.get(new Integer(classRefToUtf[i])))) {
                    return i;
                }
            }
            throw new IllegalStateException("Class not in CP: " + internalName);
        }

        int appendMethodRef(int clsIdx, String name, String desc) throws IOException {
            int utfName = newCpCount;
            int utfDesc = newCpCount + 1;
            int nat = newCpCount + 2;
            int mRef = newCpCount + 3;
            newCpCount += 4;
            cpOut.writeByte(1); cpOut.writeUTF(name);
            cpOut.writeByte(1); cpOut.writeUTF(desc);
            cpOut.writeByte(12); cpOut.writeShort(utfName); cpOut.writeShort(utfDesc);
            cpOut.writeByte(10); cpOut.writeShort(clsIdx); cpOut.writeShort(nat);
            cpOut.flush();
            return mRef;
        }

        DataReader methodsReader() {
            DataReader rt = new DataReader(tail, 0);
            rt.u2(); rt.u2(); rt.u2();
            int ifCount = rt.u2();
            rt.pos += ifCount * 2;
            int fieldCount = rt.u2();
            for (int f = 0; f < fieldCount; f++) {
                rt.pos += 6;
                int attrs = rt.u2();
                for (int a = 0; a < attrs; a++) { rt.u2(); int len = rt.s4(); rt.pos += len; }
            }
            return rt;
        }

        void writePatched(File file) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream(orig.length + cpExtra.size());
            out.write(orig, 0, cpStart - 2);
            out.write((newCpCount >> 8) & 0xFF);
            out.write(newCpCount & 0xFF);
            out.write(orig, cpStart, cpEnd - cpStart);
            byte[] extraBytes = cpExtra.toByteArray();
            out.write(extraBytes, 0, extraBytes.length);
            out.write(tail, 0, tail.length);
            writeAll(file, out.toByteArray());
        }
    }

    private static void patchVirtualGetText(byte[] code, int pos, Hashtable cp, int[] mCls, int[] mNat, int[] cUtf, int[] nName, int newMethodRef) {
        if (code[pos] != (byte) 0xB6) {
            throw new IllegalStateException("Expected invokevirtual at offset " + pos);
        }
        int oldIdx = ((code[pos + 1] & 0xFF) << 8) | (code[pos + 2] & 0xFF);
        String cls = (String) cp.get(new Integer(cUtf[mCls[oldIdx]]));
        String meth = (String) cp.get(new Integer(nName[mNat[oldIdx]]));
        if (!"de/audi/atip/hmi/view/AbstractScreenFactory".equals(cls) || !"getText".equals(meth)) {
            throw new IllegalStateException("Expected AbstractScreenFactory.getText at offset " + pos + ", got " + cls + "." + meth);
        }
        code[pos] = (byte) 0xB8; // invokestatic
        code[pos + 1] = (byte) ((newMethodRef >> 8) & 0xFF);
        code[pos + 2] = (byte) (newMethodRef & 0xFF);
    }

    private static int skipToMethods(byte[] data, Hashtable utf8Pool) throws IOException {
        DataReader r = new DataReader(data, 0);
        if (r.s4() != 0xCAFEBABE) throw new IOException("Invalid class magic");
        r.u2(); r.u2();
        int cpCount = r.u2();
        for (int i = 1; i < cpCount; i++) {
            int tag = r.u1();
            switch (tag) {
                case 1: {
                    int len = r.u2();
                    utf8Pool.put(new Integer(i), new String(data, r.pos, len, "UTF-8"));
                    r.pos += len;
                    break;
                }
                case 7: case 8: case 16: r.pos += 2; break;
                case 15: r.pos += 3; break;
                case 3: case 4: case 9: case 10: case 11: case 12: case 18: r.pos += 4; break;
                case 5: case 6: r.pos += 8; i++; break;
                default: throw new IOException("Unknown CP tag " + tag);
            }
        }
        r.u2(); r.u2(); r.u2();
        int ifCount = r.u2();
        r.pos += ifCount * 2;
        int fieldCount = r.u2();
        for (int f = 0; f < fieldCount; f++) {
            r.pos += 6;
            int attrs = r.u2();
            for (int a = 0; a < attrs; a++) {
                r.u2();
                int len = r.s4();
                r.pos += len;
            }
        }
        return r.pos;
    }

    private static int readInt(byte[] d, int off) {
        return ((d[off] & 0xFF) << 24) | ((d[off + 1] & 0xFF) << 16) | ((d[off + 2] & 0xFF) << 8) | (d[off + 3] & 0xFF);
    }

    private static void writeU2(byte[] d, int off, int val) {
        d[off] = (byte) ((val >> 8) & 0xFF);
        d[off + 1] = (byte) (val & 0xFF);
    }

    private static void writeS4(byte[] d, int off, int val) {
        d[off] = (byte) ((val >> 24) & 0xFF);
        d[off + 1] = (byte) ((val >> 16) & 0xFF);
        d[off + 2] = (byte) ((val >> 8) & 0xFF);
        d[off + 3] = (byte) (val & 0xFF);
    }

    private static byte[] readAll(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static void writeAll(File f, byte[] data) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
    }

    private static final class DataReader {
        final byte[] b;
        int pos;
        DataReader(byte[] b, int pos) { this.b = b; this.pos = pos; }
        int u1() { return b[pos++] & 0xFF; }
        int u2() { int v = ((b[pos] & 0xFF) << 8) | (b[pos + 1] & 0xFF); pos += 2; return v; }
        int s4() { int v = readInt(b, pos); pos += 4; return v; }
    }
}
