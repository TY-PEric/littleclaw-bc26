import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.util.zip.*;

/** Rewrites battlecode.world.RobotControllerImpl.canSenseLocation(MapLocation) so it answers with the same two checks
 *  as assertCanSenseLocation (onTheMap, then robot.canSenseLocation) but returns false instead of building and catching
 *  a GameActionException (whose stack trace fill was ~17% of CPU in long games). Null still throws NullPointerException. */
public class PatchRCI {
    public static void main(String[] a) throws Exception {
        byte[] in = null;
        try (ZipFile z = new ZipFile(a[0])) {
            ZipEntry e = z.getEntry("battlecode/world/RobotControllerImpl.class");
            in = z.getInputStream(e).readAllBytes();
        }
        ClassNode cn = new ClassNode();
        new ClassReader(in).accept(cn, 0);
        int patched = 0;
        for (MethodNode m : cn.methods) {
            if (!m.name.equals("canSenseLocation") || !m.desc.equals("(Lbattlecode/common/MapLocation;)Z")) continue;
            InsnList il = new InsnList();
            LabelNode onMap = new LabelNode();
            il.add(new VarInsnNode(Opcodes.ALOAD, 1));
            il.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "battlecode/world/RobotControllerImpl", "assertNotNull", "(Ljava/lang/Object;)V", false));
            il.add(new VarInsnNode(Opcodes.ALOAD, 0));
            il.add(new FieldInsnNode(Opcodes.GETFIELD, "battlecode/world/RobotControllerImpl", "gameWorld", "Lbattlecode/world/GameWorld;"));
            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "battlecode/world/GameWorld", "getGameMap", "()Lbattlecode/world/LiveMap;", false));
            il.add(new VarInsnNode(Opcodes.ALOAD, 1));
            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "battlecode/world/LiveMap", "onTheMap", "(Lbattlecode/common/MapLocation;)Z", false));
            il.add(new JumpInsnNode(Opcodes.IFNE, onMap));
            il.add(new InsnNode(Opcodes.ICONST_0));
            il.add(new InsnNode(Opcodes.IRETURN));
            il.add(onMap);
            il.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            il.add(new VarInsnNode(Opcodes.ALOAD, 0));
            il.add(new FieldInsnNode(Opcodes.GETFIELD, "battlecode/world/RobotControllerImpl", "robot", "Lbattlecode/world/InternalRobot;"));
            il.add(new VarInsnNode(Opcodes.ALOAD, 1));
            il.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "battlecode/world/InternalRobot", "canSenseLocation", "(Lbattlecode/common/MapLocation;)Z", false));
            il.add(new InsnNode(Opcodes.IRETURN));
            m.instructions = il;
            m.tryCatchBlocks.clear();
            if (m.localVariables != null) m.localVariables.clear();
            m.maxStack = 2; m.maxLocals = 2;
            patched++;
        }
        if (patched != 1) throw new IllegalStateException("expected exactly one canSenseLocation, patched " + patched);
        ClassWriter cw = new ClassWriter(0);
        cn.accept(cw);
        File out = new File(a[1], "battlecode/world/RobotControllerImpl.class");
        out.getParentFile().mkdirs();
        try (FileOutputStream f = new FileOutputStream(out)) { f.write(cw.toByteArray()); }
        System.out.println("patched canSenseLocation -> " + out);
    }
}
