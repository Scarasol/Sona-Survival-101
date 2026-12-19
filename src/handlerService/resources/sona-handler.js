// Forge 47 / coremods 5.1.6. Only weave calls here; all inventory policy lives in the game module.
var ASM = Java.type('net.minecraftforge.coremod.api.ASMAPI');
var O = Java.type('org.objectweb.asm.Opcodes');
var Field = Java.type('org.objectweb.asm.tree.FieldNode');
var Method = Java.type('org.objectweb.asm.tree.MethodNode');
var List = Java.type('org.objectweb.asm.tree.InsnList');
var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var TypeInsn = Java.type('org.objectweb.asm.tree.TypeInsnNode');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var FieldInsn = Java.type('org.objectweb.asm.tree.FieldInsnNode');
var Label = Java.type('org.objectweb.asm.tree.LabelNode');
var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var Catch = Java.type('org.objectweb.asm.tree.TryCatchBlockNode');
var tx = 'com/scarasol/sona/manager/RotTransactions';
var obs = 'com/scarasol/sona/manager/RotHandlerObservation';
var handler = 'net/minecraftforge/items/IItemHandler';
var h = 'L' + handler + ';';
var stack = 'Lnet/minecraft/world/item/ItemStack;';
var scopeType = 'L' + tx + '$HandlerInsert;';
var registration = 'sona$handlerRegistration';
var base = 'net/minecraftforge/items/ItemStackHandler';
var descriptors = {
    getStackInSlot: '(I)' + stack,
    setStackInSlot: '(I' + stack + ')V',
    extractItem: '(IIZ)' + stack,
    insertItem: '(I' + stack + 'Z)' + stack
};

function initializeCoreMod() {
    var targets = ASM.loadData('targets.json');
    return {sonaHandlers: {target: {type: 'CLASS', names: function () { return targets; }}, transformer: transform}};
}

function call(owner, name, desc) {
    return new Call(O.INVOKESTATIC, owner, name, desc, false);
}

function marker(node, name, desc, value) {
    node.fields.add(new Field(O.ACC_PUBLIC | O.ACC_STATIC | O.ACC_FINAL | O.ACC_SYNTHETIC, name, desc, null, value));
}

function mark(node) {
    node.interfaces.add(obs + '$Marked');
    node.fields.add(new Field(O.ACC_PRIVATE | O.ACC_VOLATILE | O.ACC_SYNTHETIC, registration, 'Z', null, null));
    var get = new Method(O.ACC_PUBLIC | O.ACC_SYNTHETIC, 'sona$handlerRegistered', '()Z', null, null);
    get.instructions.add(new Var(O.ALOAD, 0));
    get.instructions.add(new FieldInsn(O.GETFIELD, node.name, registration, 'Z'));
    get.instructions.add(new Insn(O.IRETURN));
    get.maxLocals = 1;
    get.maxStack = 1;
    node.methods.add(get);
    var set = new Method(O.ACC_PUBLIC | O.ACC_SYNTHETIC, 'sona$registerHandler', '()V', null, null);
    set.instructions.add(new Var(O.ALOAD, 0));
    set.instructions.add(new Insn(O.ICONST_1));
    set.instructions.add(new FieldInsn(O.PUTFIELD, node.name, registration, 'Z'));
    set.instructions.add(new Insn(O.RETURN));
    set.maxLocals = 1;
    set.maxStack = 2;
    node.methods.add(set);
}

function transform(node) {
    if (node.name == tx) {
        for (var f = 0; f < node.fields.size(); f++) {
            if (node.fields.get(f).name == 'sona$handlerObservationAbi') throw new Error('Duplicate Sona observer');
        }
        marker(node, 'sona$handlerObservationAbi', 'I', 2);
        return node;
    }
    if ((node.access & O.ACC_INTERFACE) || node.interfaces.contains(obs + '$Marked')) return node;
    var covered = false;
    for (var i = 0; i < node.methods.size(); i++) {
        var m = node.methods.get(i);
        if (m.access & (O.ACC_STATIC | O.ACC_ABSTRACT | O.ACC_NATIVE | O.ACC_BRIDGE)) continue;
        if (descriptors[m.name] != m.desc) continue;
        var ops = [];
        for (var x = m.instructions.getFirst(); x != null; x = x.getNext()) {
            if (x.getOpcode() >= 0) ops.push(x);
        }
        var delegated = node.name != base && forwardsSuper(m, ops);
        var existing = node.name == base || (m.name == 'insertItem' &&
            (node.name == 'net/minecraftforge/items/wrapper/InvWrapper' ||
             node.name == 'net/minecraftforge/items/wrapper/SidedInvWrapper' ||
             node.name == 'net/p3pp3rf1y/sophisticatedcore/inventory/InventoryHandler'));
        if (!delegated && !existing && !forwardRead(m, ops)) weave(m);
        marker(node, (delegated ? 'sona$super$' : 'sona$covered$') + m.name, 'Z', 1);
        covered = true;
    }
    if (covered) mark(node);
    return node;
}

function forwardsSuper(m, ops) {
    var args = Java.type('org.objectweb.asm.Type').getArgumentTypes(m.desc);
    if (!m.tryCatchBlocks.isEmpty() || ops.length != args.length + 3 ||
        ops[0].getOpcode() != O.ALOAD || ops[0]['var'] != 0) return false;
    for (var i = 0; i < args.length; i++) {
        if (ops[i + 1].getOpcode() != args[i].getOpcode(O.ILOAD) || ops[i + 1]['var'] != i + 1) return false;
    }
    var invoke = ops[args.length + 1];
    return invoke.getOpcode() == O.INVOKESPECIAL && invoke.name == m.name && invoke.desc == m.desc &&
        ops[args.length + 2].getOpcode() == (m.name == 'setStackInSlot' ? O.RETURN : O.ARETURN);
}

// A child read grants a route only for a straight-line, identical-slot delegation.
function forwardRead(m, ops) {
    if (m.name != 'getStackInSlot' || ops.length != 5 || !m.tryCatchBlocks.isEmpty() ||
        ops[0].getOpcode() != O.ALOAD || ops[0]['var'] != 0 || ops[1].getOpcode() != O.GETFIELD ||
        ops[2].getOpcode() != O.ILOAD || ops[2]['var'] != 1 || ops[3].getOpcode() != O.INVOKEINTERFACE ||
        ops[4].getOpcode() != O.ARETURN || ops[3].name != m.name || ops[3].desc != m.desc ||
        (ops[3].owner != handler && ops[3].owner != handler + 'Modifiable')) return false;
    m.instructions.insertBefore(ops[3], new Var(O.ALOAD, 0));
    m.instructions.set(ops[3], call(obs, 'forwardedRead', '(' + h + 'ILjava/lang/Object;)' + stack));
    m.maxStack = Math.max(m.maxStack, 3);
    return true;
}

function receiver(list) {
    list.add(new Var(O.ALOAD, 0));
    list.add(new TypeInsn(O.CHECKCAST, handler));
}

function access(list, gate, m, result, before) {
    var skip = new Label();
    list.add(new Var(O.ILOAD, gate));
    list.add(new Insn(O.ICONST_1));
    list.add(new Insn(O.IAND));
    list.add(new Jump(O.IFEQ, skip));
    receiver(list);
    list.add(new Var(O.ILOAD, 1));
    if (m.name == 'extractItem') {
        if (!before) list.add(new Var(O.ALOAD, result));
        list.add(new Var(O.ILOAD, 3));
        list.add(call(tx, before ? 'beforeObservedExtraction' : 'afterObservedExtraction',
            '(' + h + 'I' + (before ? '' : stack) + 'Z)V'));
    } else if (m.name == 'setStackInSlot') {
        list.add(call(tx, before ? 'beforeHandlerChange' : 'recordHandlerChange', '(' + h + 'I)V'));
    } else if (before) {
        list.add(call(tx, 'beforeHandlerAccess', '(' + h + 'I)V'));
    } else {
        list.add(new Var(O.ALOAD, result));
        list.add(call(tx, 'recordHandlerRead', '(' + h + 'I' + stack + ')V'));
    }
    list.add(skip);
}

function finishInsert(list, gate, scope, result, failed) {
    list.add(new Var(O.ALOAD, scope));
    list.add(failed ? new Insn(O.ACONST_NULL) : new Var(O.ALOAD, result));
    list.add(failed ? new Var(O.ALOAD, result) : new Insn(O.ACONST_NULL));
    list.add(new Var(O.ILOAD, gate));
    if (!failed) {
        // finishObservedHandlerInsert owns route cleanup even if settlement throws.
        list.add(new Insn(O.ICONST_0));
        list.add(new Var(O.ISTORE, gate));
    }
    list.add(call(tx, 'finishObservedHandlerInsert', '(' + scopeType + stack + 'Ljava/lang/Throwable;I)' + stack));
    if (failed) list.add(new Insn(O.POP));
}

function weave(m) {
    var insert = m.name == 'insertItem', write = m.name == 'setStackInSlot';
    var gate = m.maxLocals++, result = m.maxLocals++, scope = insert ? m.maxLocals++ : -1;
    var start = new Label(), end = new Label(), failure = new Label();
    var entry = new List();
    entry.add(new Var(O.ALOAD, 0));
    entry.add(new Var(O.ILOAD, 1));
    entry.add(call(obs, insert ? 'enter' : 'enterAccess', '(Ljava/lang/Object;I)I'));
    entry.add(new Var(O.ISTORE, gate));
    if (insert) {
        entry.add(new Insn(O.ACONST_NULL));
        entry.add(new Var(O.ASTORE, scope));
    }
    entry.add(start);
    if (insert) {
        var skip = new Label();
        entry.add(new Var(O.ILOAD, gate));
        entry.add(new Jump(O.IFEQ, skip));
        receiver(entry);
        entry.add(new Var(O.ALOAD, 2));
        entry.add(new Var(O.ILOAD, 3));
        entry.add(call(tx, 'beginHandlerInsert', '(' + h + stack + 'Z)' + scopeType));
        entry.add(new Var(O.ASTORE, scope));
        entry.add(skip);
    } else access(entry, gate, m, result, true);
    m.instructions.insert(entry);
    var instructions = m.instructions.toArray();
    for (var i = 0; i < instructions.length; i++) {
        if (instructions[i].getOpcode() != (write ? O.RETURN : O.ARETURN)) continue;
        var out = new List();
        if (!write) out.add(new Var(O.ASTORE, result));
        if (insert) finishInsert(out, gate, scope, result, false);
        else {
            access(out, gate, m, result, false);
            out.add(new Var(O.ILOAD, gate));
            out.add(call(obs, 'leave', '(I)V'));
            if (!write) out.add(new Var(O.ALOAD, result));
        }
        m.instructions.insertBefore(instructions[i], out);
    }
    m.instructions.add(end);
    m.instructions.add(failure);
    m.instructions.add(new Var(O.ASTORE, result));
    if (insert) finishInsert(m.instructions, gate, scope, result, true);
    else {
        m.instructions.add(new Var(O.ILOAD, gate));
        m.instructions.add(call(obs, 'leave', '(I)V'));
    }
    m.instructions.add(new Var(O.ALOAD, result));
    m.instructions.add(new Insn(O.ATHROW));
    m.tryCatchBlocks.add(new Catch(start, end, failure, null));
    m.maxStack = Math.max(m.maxStack, 5);
}
