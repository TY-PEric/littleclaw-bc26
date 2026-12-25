import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.io.*;
import java.nio.file.*;
import java.util.zip.*;

/** Rewrites battlecode/world/GameWorld.class from the engine jar so the cat path tables are built lazily (FastBfs). */
public class PatchGW {
    public static void main(String[] a) throws Exception {
        String jar = a[0], outDir = a[1];
        byte[] in;
        try (ZipFile z = new ZipFile(jar)) {
            ZipEntry e = z.getEntry("battlecode/world/GameWorld.class");
            in = z.getInputStream(e).readAllBytes();
        }
        ClassNode cn = new ClassNode();
        new ClassReader(in).accept(cn, 0);
        int shrunk = 0, inits = 0, bfs = 0, dir = 0;
        for (MethodNode mn : cn.methods) {
            if (mn.name.equals("<init>")) {
                for (AbstractInsnNode n = mn.instructions.getFirst(); n != null; n = n.getNext()) {
                    if (n instanceof MultiANewArrayInsnNode && ((MultiANewArrayInsnNode) n).desc.equals("[[Lbattlecode/common/Direction;")) {
                        AbstractInsnNode[] prev = new AbstractInsnNode[6];
                        AbstractInsnNode p = n.getPrevious();
                        for (int i = 5; i >= 0; i--) {
                            while (p != null && p.getOpcode() < 0) p = p.getPrevious();
                            prev[i] = p; p = p.getPrevious();
                        }
                        int[] want = {Opcodes.ILOAD, Opcodes.ILOAD, Opcodes.IMUL, Opcodes.ILOAD, Opcodes.ILOAD, Opcodes.IMUL};
                        for (int i = 0; i < 6; i++) if (prev[i].getOpcode() != want[i]) throw new IllegalStateException("unexpected bytecode before multianewarray");
                        for (AbstractInsnNode x : prev) mn.instructions.remove(x);
                        mn.instructions.insertBefore(n, new InsnNode(Opcodes.ICONST_0));
                        mn.instructions.insertBefore(n, new InsnNode(Opcodes.ICONST_0));
                        shrunk++;
                    }
                }
                for (AbstractInsnNode n = mn.instructions.getFirst(); n != null; n = n.getNext()) {
                    if (n.getOpcode() == Opcodes.RETURN) {
                        InsnList l = new InsnList();
                        l.add(new VarInsnNode(Opcodes.ALOAD, 0));
                        l.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "battlecode/world/FastBfs", "init", "(Lbattlecode/world/GameWorld;)V", false));
                        mn.instructions.insertBefore(n, l);
                        inits++;
                    }
                }
            } else if (mn.name.equals("bfsFromTarget") && mn.desc.equals("(Lbattlecode/common/MapLocation;I)V")) {
                mn.instructions.clear(); mn.tryCatchBlocks.clear(); mn.localVariables = null;
                mn.instructions.add(new InsnNode(Opcodes.RETURN));
                bfs++;
            } else if (mn.name.equals("getBfsDir") && mn.desc.equals("(Lbattlecode/common/MapLocation;Lbattlecode/common/MapLocation;I)Lbattlecode/common/Direction;")) {
                mn.instructions.clear(); mn.tryCatchBlocks.clear(); mn.localVariables = null;
                mn.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                mn.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
                mn.instructions.add(new VarInsnNode(Opcodes.ALOAD, 2));
                mn.instructions.add(new VarInsnNode(Opcodes.ILOAD, 3));
                mn.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "battlecode/world/FastBfs", "dir",
                        "(Lbattlecode/world/GameWorld;Lbattlecode/common/MapLocation;Lbattlecode/common/MapLocation;I)Lbattlecode/common/Direction;", false));
                mn.instructions.add(new InsnNode(Opcodes.ARETURN));
                dir++;
            }
        }
        if (shrunk != 2 || inits < 1 || bfs != 1 || dir != 1) throw new IllegalStateException("patch points: " + shrunk + " " + inits + " " + bfs + " " + dir);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        Path out = Paths.get(outDir, "battlecode", "world", "GameWorld.class");
        Files.createDirectories(out.getParent());
        Files.write(out, cw.toByteArray());
        System.out.println("patched GameWorld: tables 2, init calls " + inits + ", bfsFromTarget, getBfsDir -> " + out);
    }
}
