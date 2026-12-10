package sonaexperiment;

import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformationService;
import cpw.mods.modlauncher.api.ITransformer;
import cpw.mods.modlauncher.api.ITransformerVotingContext;
import cpw.mods.modlauncher.api.TransformerVoteResult;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.forgespi.language.ModFileScanData;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.*;

import java.util.*;

/**
 * Separate early-service experiment, not part of Sona's production mod jar.
 */
public final class HandlerIdentityTransformationProbe implements ITransformationService, Opcodes {
    private static final String HANDLER = "net/minecraftforge/items/IItemHandler";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final String TX = "com/scarasol/sona/manager/RotTransactions";
    private static final String OBSERVATION = "com/scarasol/sona/manager/RotHandlerObservation";
    private static final String SCOPE = "L" + TX + "$HandlerInsert;";

    @Override public String name() { return "sona_handler_identity_experiment"; }
    @Override public void initialize(IEnvironment environment) {}
    @Override public void onLoad(IEnvironment environment, Set<String> services) {}

    @Override
    public List<ITransformer> transformers() {
        var files = FMLLoader.getLoadingModList().getModFiles();
        Map<String, ModFileScanData.ClassData> classes = new HashMap<>();
        for (var file : files) {
            for (var data : file.getFile().getScanResult().getClasses()) {
                classes.put(data.clazz().getInternalName(), data);
            }
        }
        Set<ITransformer.Target> targets = new HashSet<>();
        for (String candidate : classes.keySet()) {
            if (candidate.startsWith("com/scarasol/sona/manager/RotItemHandlerWrapper")) continue;
            if (handler(candidate, classes, new HashSet<>())) {
                targets.add(ITransformer.Target.targetClass(candidate.replace('/', '.')));
            }
        }
        System.out.println("SONA IDENTITY EXPERIMENT: scanned " + classes.size() + " classes; targeted " + targets.size());
        targets.stream().map(ITransformer.Target::getClassName).sorted()
                .forEach(name -> System.out.println("SONA TARGET " + name));
        if (targets.isEmpty()) throw new IllegalStateException("No handler classes discovered");
        targets.add(ITransformer.Target.targetClass(TX.replace('/', '.')));
        return List.of(new Transformer(targets));
    }

    private static boolean handler(String name, Map<String, ModFileScanData.ClassData> classes, Set<String> seen) {
        if (HANDLER.equals(name)) return true;
        if (!seen.add(name)) return false;
        var data = classes.get(name);
        if (data == null) return false;
        if (data.parent() != null && handler(data.parent().getInternalName(), classes, seen)) return true;
        for (Type iface : data.interfaces()) {
            if (handler(iface.getInternalName(), classes, seen)) return true;
        }
        return false;
    }

    public static final class Transformer implements ITransformer<ClassNode> {
        private final Set<Target> targets;
        Transformer(Set<Target> targets) { this.targets = Set.copyOf(targets); }
        @Override public Set<Target> targets() { return targets; }
        @Override public TransformerVoteResult castVote(ITransformerVotingContext context) {
            return TransformerVoteResult.YES;
        }
        @Override public ClassNode transform(ClassNode node, ITransformerVotingContext context) {
            if (node.name.equals(TX)) {
                node.fields.add(new FieldNode(ACC_PUBLIC | ACC_STATIC | ACC_FINAL | ACC_SYNTHETIC,
                        "sona$handlerObservationInstalled", "Z", null, 1));
                return node;
            }
            if (node.name.equals("net/minecraftforge/items/ItemStackHandler")) return node;
            for (MethodNode method : node.methods) {
                if ((method.access & (ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE | ACC_BRIDGE)) != 0) continue;
                String name = method.name;
                String desc = method.desc;
                if (name.equals("getStackInSlot") && desc.equals("(I)" + STACK)) {
                    access(method, false, false, forwardsRead(method));
                } else if (name.equals("setStackInSlot") && desc.equals("(I" + STACK + ")V")) {
                    access(method, true, false, false);
                } else if (name.equals("extractItem") && desc.equals("(IIZ)" + STACK)) {
                    access(method, false, true, false);
                } else if (name.equals("insertItem") && desc.equals("(I" + STACK + "Z)" + STACK)) {
                    if (node.name.equals("net/minecraftforge/items/wrapper/InvWrapper")
                            || node.name.equals("net/minecraftforge/items/wrapper/SidedInvWrapper")
                            || node.name.equals("net/p3pp3rf1y/sophisticatedcore/inventory/InventoryHandler")) continue;
                    insert(method);
                } else continue;
                System.out.println("SONA TRANSFORMED " + node.name + "." + name + desc);
            }
            return node;
        }
    }

    // A verified identity forwarding read adds no new storage origin.
    private static boolean forwardsRead(MethodNode method) {
        List<AbstractInsnNode> instructions = Arrays.stream(method.instructions.toArray())
                .filter(insn -> insn.getOpcode() >= 0).toList();
        if (instructions.size() != 5) return false;
        if (!(instructions.get(0) instanceof VarInsnNode receiver) || receiver.getOpcode() != ALOAD || receiver.var != 0
                || !(instructions.get(1) instanceof FieldInsnNode field) || field.getOpcode() != GETFIELD
                || !(instructions.get(2) instanceof VarInsnNode slot) || slot.getOpcode() != ILOAD || slot.var != 1
                || !(instructions.get(3) instanceof MethodInsnNode invoke) || invoke.getOpcode() != INVOKEINTERFACE
                || instructions.get(4).getOpcode() != ARETURN) return false;
        return (invoke.owner.equals(HANDLER) || invoke.owner.equals(HANDLER + "Modifiable"))
                && invoke.name.equals(method.name) && invoke.desc.equals(method.desc)
                && method.tryCatchBlocks.isEmpty();
    }

    private static MethodInsnNode call(String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, TX, name, desc, false);
    }
    private static void receiver(InsnList out) {
        out.add(new VarInsnNode(ALOAD, 0));
        out.add(new VarInsnNode(ILOAD, 1));
    }
    private static void enter(InsnList out, int gate) {
        out.add(new VarInsnNode(ALOAD, 0));
        out.add(new MethodInsnNode(INVOKESTATIC, OBSERVATION, "enter", "(L" + HANDLER + ";)Z", false));
        out.add(new VarInsnNode(ISTORE, gate));
    }
    private static void leave(InsnList out, int gate) {
        out.add(new VarInsnNode(ILOAD, gate));
        out.add(new MethodInsnNode(INVOKESTATIC, OBSERVATION, "leave", "(Z)V", false));
    }
    private static void access(MethodNode m, boolean write, boolean extraction, boolean forwardingRead) {
        int gate = m.maxLocals++;
        int local = m.maxLocals++;
        LabelNode start = new LabelNode(), end = new LabelNode(), failure = new LabelNode();
        InsnList entry = new InsnList();
        enter(entry, gate);
        entry.add(start);
        if (!forwardingRead) {
            LabelNode skipped = new LabelNode();
            entry.add(new VarInsnNode(ILOAD, gate));
            entry.add(new JumpInsnNode(IFEQ, skipped));
            receiver(entry);
            if (extraction) {
                entry.add(new VarInsnNode(ILOAD, 3));
                entry.add(call("experimentBeforeExtraction", "(L" + HANDLER + ";IZ)V"));
            } else {
                entry.add(call(write ? "beforeHandlerChange" : "beforeHandlerAccess", "(L" + HANDLER + ";I)V"));
            }
            entry.add(skipped);
        }
        m.instructions.insert(entry);
        for (AbstractInsnNode insn : m.instructions.toArray()) {
            int opcode = insn.getOpcode();
            if (opcode != (write ? RETURN : ARETURN)) continue;
            InsnList out = new InsnList();
            if (!write) out.add(new VarInsnNode(ASTORE, local));
            if (!forwardingRead) {
                LabelNode skipped = new LabelNode();
                out.add(new VarInsnNode(ILOAD, gate));
                out.add(new JumpInsnNode(IFEQ, skipped));
                if (write) {
                    receiver(out);
                    out.add(call("recordHandlerChange", "(L" + HANDLER + ";I)V"));
                } else {
                    receiver(out);
                    out.add(new VarInsnNode(ALOAD, local));
                    if (extraction) {
                        out.add(new VarInsnNode(ILOAD, 3));
                        out.add(call("experimentAfterExtraction", "(L" + HANDLER + ";I" + STACK + "Z)V"));
                    } else out.add(call("recordHandlerRead", "(L" + HANDLER + ";I" + STACK + ")V"));
                }
                out.add(skipped);
            }
            leave(out, gate);
            if (!write) out.add(new VarInsnNode(ALOAD, local));
            m.instructions.insertBefore(insn, out);
        }
        m.instructions.add(end);
        m.instructions.add(failure);
        m.instructions.add(new VarInsnNode(ASTORE, local));
        InsnList cleanup = new InsnList();
        leave(cleanup, gate);
        cleanup.add(new VarInsnNode(ALOAD, local));
        cleanup.add(new InsnNode(ATHROW));
        m.instructions.add(cleanup);
        m.tryCatchBlocks.add(new TryCatchBlockNode(start, end, failure, null));
    }
    private static void insert(MethodNode m) {
        int gate = m.maxLocals++;
        int scope = m.maxLocals++;
        int local = m.maxLocals++;
        LabelNode start = new LabelNode(), end = new LabelNode(), failure = new LabelNode();
        InsnList entry = new InsnList();
        enter(entry, gate);
        entry.add(new InsnNode(ACONST_NULL));
        entry.add(new VarInsnNode(ASTORE, scope));
        entry.add(start);
        LabelNode skipped = new LabelNode();
        entry.add(new VarInsnNode(ILOAD, gate));
        entry.add(new JumpInsnNode(IFEQ, skipped));
        entry.add(new VarInsnNode(ALOAD, 0));
        entry.add(new VarInsnNode(ALOAD, 2));
        entry.add(new VarInsnNode(ILOAD, 3));
        entry.add(call("beginHandlerInsert", "(L" + HANDLER + ";" + STACK + "Z)" + SCOPE));
        entry.add(new VarInsnNode(ASTORE, scope));
        entry.add(skipped);
        m.instructions.insert(entry);
        for (AbstractInsnNode insn : m.instructions.toArray()) {
            if (insn.getOpcode() != ARETURN) continue;
            InsnList out = new InsnList();
            out.add(new VarInsnNode(ASTORE, local));
            out.add(new VarInsnNode(ALOAD, scope));
            out.add(new VarInsnNode(ALOAD, local));
            out.add(new InsnNode(ACONST_NULL));
            out.add(new VarInsnNode(ILOAD, gate));
            out.add(new InsnNode(ICONST_0));
            out.add(new VarInsnNode(ISTORE, gate));
            out.add(call("finishObservedHandlerInsert", "(" + SCOPE + STACK + "Ljava/lang/Throwable;Z)" + STACK));
            m.instructions.insertBefore(insn, out);
        }
        m.instructions.add(end);
        m.instructions.add(failure);
        m.instructions.add(new VarInsnNode(ASTORE, local));
        m.instructions.add(new VarInsnNode(ALOAD, scope));
        m.instructions.add(new InsnNode(ACONST_NULL));
        m.instructions.add(new VarInsnNode(ALOAD, local));
        m.instructions.add(new VarInsnNode(ILOAD, gate));
        m.instructions.add(call("finishObservedHandlerInsert", "(" + SCOPE + STACK + "Ljava/lang/Throwable;Z)" + STACK));
        m.instructions.add(new InsnNode(POP));
        m.instructions.add(new VarInsnNode(ALOAD, local));
        m.instructions.add(new InsnNode(ATHROW));
        m.tryCatchBlocks.add(new TryCatchBlockNode(start, end, failure, null));
    }
}
