package com.syaru.ae2craftingoptimizer.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

public final class ProviderRouteOwnership {
    private ProviderRouteOwnership() {}
    static final String REG = "appeng/me/service/helpers/NetworkCraftingProviders";
    static final String STATE = REG+"$ProviderState";
    static final String PROC = "appeng/crafting/pattern/AEProcessingPattern";
    static final String CRAFT = "appeng/crafting/pattern/AECraftingPattern";
    static final String ITEM = "appeng/api/stacks/AEItemKey";
    private static final String MIX="com/syaru/ae2craftingoptimizer/mixin/", JSON="ae2_crafting_optimizer.mixins.json:";
    private static final String REG_M="NativeCraftingProviderIndexMixin", PROC_M="SparseProviderInputCopyMixin",
            CRAFT_M="CraftingPatternExecutionRemainderMixin", KEY_M="ThunderboltReturnItemKeyInvoker";
    static final String NODE="(Lappeng/api/networking/IGridNode;)V";
    static final String MEDIUMS="getMediums(Lappeng/api/crafting/IPatternDetails;)Ljava/lang/Iterable;";
    static final List<String> KEYS=List.of("hashCode()I","equals(Ljava/lang/Object;)Z");
    static final List<String> PROVIDER=List.of(MEDIUMS,"addProvider"+NODE,"removeProvider"+NODE);
    private static final String OPT = "com/syaru/ae2craftingoptimizer/optimization/NativeCraftingProviderIndex";
    private static final int REG_B=1,PROC_B=2,CRAFT_B=4,ITEM_B=8;
    private static volatile int seen, veto, confirmed;
    private static final long[] retry=new long[3];
    private static final Map<String,String> SHAPES=Map.of(
            REG,"863cdea643d26c9376f5d624cd9322583d72d06e24f226f0490350d3af9ab33f",
            PROC,"1c2ca527d26c15dd4c57f97aef00bef869fa35fadb5879568e34caad7fbf6ecb",
            CRAFT,"4212381394acae3792ae73ecbfdcca0cb8f514e8f219b77c6261c98174e9ded8",
            ITEM,"f8a321a35b8c6c2412ce10674ee50ec53a1fa49423f6be75213c3220b3f470bd");

    public static boolean requested(){return OrderedExecutionFeatures.craftingRequested() || Boolean.getBoolean("aco.measure.nativeCraftingProviderIndex");}
    public static boolean registry(){return permit(REG_B,0);}
    public static boolean processing(){return permit(PROC_B,1);}
    public static boolean crafting(){return permit(CRAFT_B,2);}

    public static boolean advancedProcessing(Class<?> type) {
        return processing() && AdvancedProcessingOwner.VERIFIED.get(type);
    }

    private static final class AdvancedProcessingOwner {
        private static final String TYPE = "net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern";
        private static final ClassValue<Boolean> VERIFIED = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                // The directional map is mutable. The pinned subclass inherits both identity
                // methods, which use the encoded definition and never read that map.
                return type.getName().equals(TYPE)
                        && type.getSuperclass() == appeng.crafting.pattern.AEProcessingPattern.class
                        && type.getClassLoader() == appeng.crafting.pattern.AEProcessingPattern.class.getClassLoader()
                        && !Comparable.class.isAssignableFrom(type)
                        && OptionalAddonMixinContracts.matchesClass("advanced_ae", TYPE.replace('.', '/') + ".class",
                                "effd4b7d0d07cf51d9260fdb4593c933f5a1d48bc62457023d5e3503afec92d6")
                        && ScopedTransformOwners.matchesPhysical(TYPE, Set.of(), Set.of());
            }
        };
    }

    private static boolean permit(int bit,int slot){
        int required=bit==REG_B?REG_B:bit|REG_B;
        if ((veto&(required|(bit==REG_B?0:ITEM_B)))!=0 || (seen&required)!=required)return false;
        if ((confirmed&bit)!=0)return true;
        synchronized(ProviderRouteOwnership.class){
            if ((confirmed&bit)!=0)return true;
            long now=System.nanoTime();
            if(retry[slot]!=0&&now-retry[slot]<0)return false;
            retry[slot]=now+1_000_000_000L;
            boolean ok;
            if(bit==REG_B) ok=only(REG,REG_M,Set.of(JSON+REG_M));
            else {
                boolean key=(seen&ITEM_B)!=0
                        ? only(ITEM,KEY_M,Set.of(JSON+KEY_M)) : ScopedTransformOwners.matchesPhysical(ITEM,Set.of(),Set.of());
                ok=key && registry() && ScopedTransformOwners.matchesPhysical(STATE,Set.of(),Set.of())
                        && (bit==PROC_B
                        ? only(PROC,PROC_M,Set.of(JSON+PROC_M,JSON+"NativeProcessingPatternCountedMemoMixin","extendedae_plus.mixins.json:ae2.AEProcessingPatternMixin"))
                        : only(CRAFT,CRAFT_M,Set.of(JSON+CRAFT_M,JSON+"CraftingPatternTaggedValidationMixin")));
            }
            if(ok)confirmed|=bit;
            return ok;
        }
    }
    private static boolean only(String target,String required,Set<String> allowed){
        return ScopedTransformOwners.matchesPhysical(target,Set.of(JSON+required),allowed);
    }

    public static synchronized void observe(ClassNode n,String full,boolean rawPins){
        if(!requested() || n==null || full==null)return;
        int bit;String mixin;
        switch(n.name){
            case REG -> {bit=REG_B;mixin=REG_M;}
            case PROC -> {bit=PROC_B;mixin=PROC_M;}
            case CRAFT -> {bit=CRAFT_B;mixin=CRAFT_M;}
            case ITEM -> {bit=ITEM_B;mixin=KEY_M;}
            default -> {return;}
        }
        if(!(MIX+mixin).equals(full.replace('.','/')))return;
        boolean verified=rawPins&&valid(n);
        if(bit==REG_B && verified){
            verified=scope(n);
            if(verified)OrderedMethodWitness.observe(n,full,true,Map.of(
                    "<init>()V",List.of(MIX+REG_M+"#aco$useProviderIndex(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V"),
                    MEDIUMS,List.of(),"addProvider"+NODE,List.of(),"removeProvider"+NODE,List.of()));
        }else if(bit==CRAFT_B && verified){
            OrderedMethodWitness.observe(n,full,true,Map.of("hashCode()I",List.of(),"equals(Ljava/lang/Object;)Z",List.of()));
        }
        if (bit == REG_B || bit == CRAFT_B) PhysicalMaterialWitness.observe(n, verified);
        // PROC and ITEM already have PhysicalMethodBindings callers. Never overwrite another owner's runtime veto.
        if(verified)seen|=bit;else veto|=bit;
    }
    static boolean valid(ClassNode n){
        if(n.name.equals(ITEM)&&(n.access&Opcodes.ACC_FINAL)==0)return false;
        if(n.name.equals(PROC)||n.name.equals(CRAFT)){
            if(n.interfaces.contains("java/lang/Comparable")
                    || !field(n,"definition","L"+ITEM+";",Opcodes.ACC_FINAL))return false;
        }else if(n.name.equals(ITEM)){
            for(String f:List.of("hashCode:I","item:Lnet/minecraft/world/item/Item;","internedTag:L"+ITEM+"$InternedTag;","internedCaps:L"+ITEM+"$InternedTag;")){
                int at=f.indexOf(':');if(!field(n,f.substring(0,at),f.substring(at+1),Opcodes.ACC_FINAL))return false;
            }
        }else if(n.name.equals(REG)){
            if(!field(n,"craftingMethods","Ljava/util/Map;",Opcodes.ACC_PRIVATE))return false;
            for(var m:n.methods)for(var ins:m.instructions)
                if(ins instanceof FieldInsnNode f&&REG.equals(f.owner)&&f.name.equals("craftingMethods")
                        && !m.name.equals("<init>") && !(m.name+m.desc).equals(MEDIUMS)
                        && !(m.name.equals("aco$useProviderIndex")||m.name.endsWith("$aco$useProviderIndex")))return false;
        }else return false;
        return SHAPES.get(n.name).equals(digest(n,n.name.equals(REG)?PROVIDER:KEYS));
    }
    private static boolean field(ClassNode n,String name,String desc,int access){
        return n.fields.stream().filter(f->f.name.equals(name)).count()==1 && n.fields.stream().anyMatch(f->f.name.equals(name)
                && f.desc.equals(desc)&&(f.access&(access|Opcodes.ACC_STATIC))==access);
    }
    private static boolean scope(ClassNode n){
        for(var m:n.methods)if((m.name.equals("addProvider")||m.name.equals("removeProvider"))&&m.desc.equals(NODE)){
            // The field is set once by the constructor; the exact native methods have no other field assignment.
            LabelNode start=new LabelNode(),end=new LabelNode();InsnList prologue=scopeCall("beginRegistry");prologue.add(start);
            m.instructions.insert(prologue);
            for(var ins:m.instructions.toArray())if(ins.getOpcode()==Opcodes.RETURN)m.instructions.insertBefore(ins,scopeCall("endRegistry"));
            m.instructions.add(end);LabelNode handler=new LabelNode();m.instructions.add(handler);
            m.instructions.add(new FrameNode(Opcodes.F_FULL,2,new Object[]{REG,"appeng/api/networking/IGridNode"},1,new Object[]{"java/lang/Throwable"}));
            m.instructions.add(scopeCall("endRegistry"));m.instructions.add(new InsnNode(Opcodes.ATHROW));
            m.tryCatchBlocks.add(new TryCatchBlockNode(start,end,handler,null));m.maxStack=Math.max(m.maxStack,2);
        }
        return true;
    }
    private static InsnList scopeCall(String name){
        InsnList list=new InsnList();list.add(new VarInsnNode(Opcodes.ALOAD,0));
        list.add(new FieldInsnNode(Opcodes.GETFIELD,REG,"craftingMethods","Ljava/util/Map;"));
        list.add(new MethodInsnNode(Opcodes.INVOKESTATIC,OPT,name,"(Ljava/util/Map;)V",false));return list;
    }
    /** Fingerprints executable operands and jump destinations for the pinned pure paths. */
    static String digest(ClassNode n,List<String> wanted){
        return digest(n, wanted, false);
    }

    static String digest(ClassNode n, List<String> wanted, boolean allowStatic) {
        StringBuilder s=new StringBuilder();
        for(String sig:wanted){
            var found=n.methods.stream().filter(m->(m.name+m.desc).equals(sig)).toList();
            if(found.size()!=1)return "";
            MethodNode m=found.get(0);
            if ((m.access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT | Opcodes.ACC_SYNCHRONIZED)) != 0
                    || !allowStatic && (m.access & Opcodes.ACC_STATIC) != 0 || !m.tryCatchBlocks.isEmpty()) return "";
            s.append(sig).append('\n');
            IdentityHashMap<LabelNode,Integer> offsets=new IdentityHashMap<>();int op=0;
            for(var i:m.instructions){if(i instanceof LabelNode l)offsets.put(l,op);if(i.getOpcode()>=0)op++;}
            for(var i:m.instructions){if(i.getOpcode()<0)continue;s.append(i.getOpcode()).append(':');
                if(i instanceof VarInsnNode v)s.append(v.var);
                else if(i instanceof FieldInsnNode f)s.append(f.owner).append('.').append(f.name).append(f.desc);
                else if(i instanceof MethodInsnNode f)s.append(f.owner).append('.').append(f.name).append(f.desc).append(f.itf);
                else if(i instanceof JumpInsnNode j)s.append(offsets.get(j.label));
                else if(i instanceof TypeInsnNode t)s.append(t.desc);
                else if(i instanceof LdcInsnNode l)s.append(l.cst.getClass().getName()).append(l.cst);
                else if(i instanceof InvokeDynamicInsnNode d)s.append(d.name).append(d.desc).append(d.bsm).append(java.util.Arrays.deepToString(d.bsmArgs));
                else if(!(i instanceof InsnNode))return "";
                s.append('\n');
            }
        }
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.toString().getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException missing){throw new IllegalStateException(missing);}
    }
}
