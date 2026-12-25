package net.ryuya_dev.simejiclean;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.NarrowLiteralInstruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.iface.reference.FieldReference;
import org.jf.dexlib2.iface.reference.MethodReference;
import org.jf.dexlib2.iface.value.IntEncodedValue;

final class CampaignPopupDiscovery {
  private static final String DIALOG = "Landroid/app/Dialog;";
  private static final String CANCEL_LISTENER = "Landroid/content/DialogInterface$OnCancelListener;";
  static final String KEYBOARD_CONSTANT = "CONDITION_KBD";
  static final int KEYBOARD = 1;

  record Evidence(DexPopupDiscovery.Signature filter, String trigger, List<DexPopupDiscovery.Signature> callers) {
    Evidence withCallers(List<DexPopupDiscovery.Signature> found) {
      return new Evidence(filter, trigger, DexPopupDiscovery.checkedCallers(found));
    }
  }

  static Evidence find(Collection<? extends ClassDef> classes, int layout) {
    Evidence target = findTarget(classes, layout);
    return target.withCallers(
        DexPopupDiscovery.collectCallers(classes, null, target.filter()).campaign());
  }

  static Evidence findTarget(Collection<? extends ClassDef> classes, int layout) {
    if (layout == 0) throw new IllegalStateException("Campaign popup layout unavailable");
    List<Evidence> candidates = new ArrayList<>();
    for (ClassDef type : classes) {
      if (!type.getInterfaces().contains(CANCEL_LISTENER)) continue;
      boolean keyboardConstant = false;
      for (var field : type.getStaticFields()) {
        keyboardConstant |= KEYBOARD_CONSTANT.equals(field.getName())
            && "I".equals(field.getType())
            && Modifier.isFinal(field.getAccessFlags())
            && field.getInitialValue() instanceof IntEncodedValue value
            && value.getValue() == KEYBOARD;
      }
      if (!keyboardConstant) continue;
      boolean campaignDialog = false;
      List<Evidence> filters = new ArrayList<>();
      for (Method method : type.getMethods()) {
        if (!method.getParameterTypes().isEmpty()
            || Modifier.isStatic(method.getAccessFlags())
            || method.getImplementation() == null) continue;
        if (DIALOG.equals(method.getReturnType())) campaignDialog |= inflatesCampaign(method, layout);
        if ("Z".equals(method.getReturnType())) {
          String field = triggerField(method, type.getType());
          if (field != null) filters.add(new Evidence(DexPopupDiscovery.Signature.of(method), field, List.of()));
        }
      }
      if (campaignDialog) candidates.addAll(filters);
    }
    if (candidates.size() != 1)
      throw new IllegalStateException("Campaign popup candidates=" + candidates.size());
    return candidates.get(0);
  }

  private static boolean inflatesCampaign(Method method, int layout) {
    boolean resource = false, inflate = false, attach = false;
    for (Instruction instruction : method.getImplementation().getInstructions()) {
      if (instruction instanceof NarrowLiteralInstruction literal && literal.getNarrowLiteral() == layout)
        resource = true;
      if (instruction instanceof ReferenceInstruction r && r.getReference() instanceof MethodReference ref) {
        var call = DexPopupDiscovery.Signature.of(ref);
        inflate |= call.owner().equals("Landroid/view/LayoutInflater;")
            && call.name().equals("inflate")
            && call.parameters().equals(List.of("I", "Landroid/view/ViewGroup;"))
            && call.returns().equals("Landroid/view/View;");
        attach |= call.owner().equals(DIALOG)
            && call.name().equals("setContentView")
            && call.parameters().equals(List.of("Landroid/view/View;"))
            && call.returns().equals("V");
      }
    }
    return resource && inflate && attach;
  }

  private static String triggerField(Method method, String owner) {
    Set<String> fields = new HashSet<>();
    boolean testsTrigger = false;
    for (Instruction instruction : method.getImplementation().getInstructions()) {
      if (!(instruction instanceof ReferenceInstruction r)) continue;
      if (instruction.getOpcode() == Opcode.IGET && r.getReference() instanceof FieldReference field
          && field.getDefiningClass().equals(owner) && "I".equals(field.getType())) fields.add(field.getName());
      if (r.getReference() instanceof MethodReference ref && ref.getDefiningClass().equals(owner)) {
        var called = DexPopupDiscovery.Signature.of(ref);
        testsTrigger |= called.parameters().equals(List.of("I")) && "Z".equals(called.returns());
      }
    }
    return testsTrigger && fields.size() == 1 ? fields.iterator().next() : null;
  }

  private CampaignPopupDiscovery() {}
}
