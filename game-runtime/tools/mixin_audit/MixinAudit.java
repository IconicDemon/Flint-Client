import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;

/**
 * R12 mixin audit (dev-only): for one Flint runtime jar and the Minecraft jar(s) it runs on (in the names the jar uses), lists
 * every injector / accessor whose target method, field or @At member doesn't exist in Minecraft: a hook that can't apply.
 * usage: java -cp asm.jar MixinAudit.java MOD_JAR MC_JAR [MC_JAR...]
 * Output: one line per problem "MISS <mixin>#<handler> <kind> <what> require=<n>", then a summary.
 */
public class MixinAudit {
	static final Map<String, ClassInfo> MC = new HashMap<>();

	static final class ClassInfo {
		String name, superName;
		String[] interfaces = new String[0];
		final Set<String> methods = new HashSet<>(); // name + desc
		final Set<String> methodNames = new HashSet<>();
		final Set<String> fields = new HashSet<>();
	}

	static final class Ann {
		final String desc;
		final Map<String, Object> values = new LinkedHashMap<>();
		Ann(String desc) { this.desc = desc; }
	}

	static class AnnReader extends AnnotationVisitor {
		final Ann ann;
		AnnReader(Ann ann) { super(Opcodes.ASM9); this.ann = ann; }
		@Override public void visit(String name, Object value) { put(name, value); }
		@Override public void visitEnum(String name, String desc, String value) { put(name, value); }
		void put(String name, Object v) { ann.values.put(name, v); }
		@Override public AnnotationVisitor visitAnnotation(String name, String desc) {
			Ann sub = new Ann(desc); put(name, sub); return new AnnReader(sub);
		}
		@Override public AnnotationVisitor visitArray(String name) {
			List<Object> list = new ArrayList<>(); put(name, list);
			return new AnnotationVisitor(Opcodes.ASM9) {
				@Override public void visit(String n, Object value) { list.add(value); }
				@Override public void visitEnum(String n, String d, String value) { list.add(value); }
				@Override public AnnotationVisitor visitAnnotation(String n, String desc) { Ann sub = new Ann(desc); list.add(sub); return new AnnReader(sub); }
			};
		}
	}

	/** Allowed misses for this line: "mixin#handler" (from --allow FILE, lines "LINES MIXIN#HANDLER REASON", LINES comma-separated). */
	static final Set<String> ALLOWED = new HashSet<>();
	static int problems, allowed;

	static void report(String where, String what) {
		if (ALLOWED.contains(where)) {
			allowed++;
			System.out.println("ALLOWED " + where + " " + what);
		} else {
			problems++;
			System.out.println("MISS " + where + " " + what);
		}
	}

	public static void main(String[] argv) throws Exception {
		List<String> args = new ArrayList<>(Arrays.asList(argv));
		String line = null;
		java.nio.file.Path allow = null;
		for (int i = 0; i < args.size(); ) {
			if (args.get(i).equals("--line")) { line = args.remove(i + 1); args.remove(i); }
			else if (args.get(i).equals("--allow")) { allow = java.nio.file.Path.of(args.remove(i + 1)); args.remove(i); }
			else i++;
		}
		if (allow != null && line != null) {
			for (String l : java.nio.file.Files.readAllLines(allow)) {
				String[] p = l.strip().split("\\s+", 3);
				if (p.length >= 2 && !p[0].startsWith("#") && Arrays.asList(p[0].split(",")).contains(line)) {
					ALLOWED.add(p[1]);
				}
			}
		}
		for (int i = 1; i < args.size(); i++) {
			readMc(args.get(i));
		}
		int checked = 0;
		try (ZipFile zip = new ZipFile(args.get(0))) {
			for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
				ZipEntry entry = e.nextElement();
				if (!entry.getName().endsWith(".class") || !entry.getName().contains("/mixin/")) {
					continue;
				}
				byte[] bytes = zip.getInputStream(entry).readAllBytes();
				List<Ann> classAnns = new ArrayList<>();
				List<Object[]> methods = new ArrayList<>(); // name, desc, List<Ann>
				new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
					@Override public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
						Ann a = new Ann(desc); classAnns.add(a); return new AnnReader(a);
					}
					@Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
						List<Ann> anns = new ArrayList<>();
						methods.add(new Object[] {name, desc, anns});
						return new MethodVisitor(Opcodes.ASM9) {
							@Override public AnnotationVisitor visitAnnotation(String d, boolean v) { Ann a = new Ann(d); anns.add(a); return new AnnReader(a); }
						};
					}
				}, ClassReader.SKIP_CODE);
				Ann mixin = classAnns.stream().filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).findFirst().orElse(null);
				if (mixin == null) {
					continue;
				}
				List<String> targets = new ArrayList<>();
				for (Object t : list(mixin.values.get("value"))) {
					targets.add(((Type) t).getInternalName());
				}
				for (Object t : list(mixin.values.get("targets"))) {
					targets.add(((String) t).replace('.', '/'));
				}
				String mixinName = entry.getName().replace(".class", "").replaceAll(".*/mixin/", "");
				boolean external = targets.stream().noneMatch(MC::containsKey);
				if (external) {
					System.out.println("SKIP " + mixinName + " targets " + targets + " (not Minecraft)");
					continue;
				}
				for (Object[] m : methods) {
					@SuppressWarnings("unchecked") List<Ann> anns = (List<Ann>) m[2];
					for (Ann a : anns) {
						String kind = a.desc.substring(a.desc.lastIndexOf('/') + 1, a.desc.length() - 1);
						Object require = a.values.getOrDefault("require", "default");
						String where = mixinName + "#" + m[0];
						if (a.desc.equals("Lorg/spongepowered/asm/mixin/gen/Accessor;") || a.desc.equals("Lorg/spongepowered/asm/mixin/gen/Invoker;")) {
							boolean invoker = kind.equals("Invoker");
							String name = (String) a.values.get("value");
							if (name == null) {
								name = derive((String) m[0], invoker);
							}
							checked++;
							boolean ok = false;
							for (String t : targets) {
								ClassInfo c = MC.get(t);
								if (c != null && (invoker ? c.methodNames.contains(name) : c.fields.contains(name))) {
									ok = true;
								}
							}
							if (!ok) {
								report(where, kind + " " + name + " in " + targets);
							}
							continue;
						}
						if (!isInjector(a.desc)) {
							continue;
						}
						for (Object sel : list(a.values.get("method"))) {
							checked++;
							String s = (String) sel;
							if (!methodExists(targets, s)) {
								report(where, kind + " method " + s + " in " + targets + " require=" + require);
							}
						}
						List<Object> ats = new ArrayList<>(list(a.values.get("at")));
						if (a.values.get("at") instanceof Ann one) {
							ats = List.of(one);
						}
						for (Object at : ats) {
							if (!(at instanceof Ann atAnn)) {
								continue;
							}
							String target = (String) atAnn.values.get("target");
							if (target == null || target.isEmpty()) {
								continue;
							}
							checked++;
							String why = memberProblem(target);
							if (why != null) {
								report(where, kind + " @At(" + atAnn.values.get("value") + ") " + target + " : " + why + " require=" + require);
							}
						}
					}
				}
			}
		}
		System.out.println("SUMMARY checked=" + checked + " problems=" + problems + " allowed=" + allowed);
		if (problems > 0) {
			System.out.println("A Flint mixin hook targets something this Minecraft doesn't have, so it would be skipped without a word (defaultRequire 0). Fix its name (shared-sources rules / the line's overlay), or, when the line genuinely lacks it, add it to tools/mixin_audit/allowlist.txt with the reason.");
			System.exit(1);
		}
	}

	static String derive(String handler, boolean invoker) {
		String n = handler.replaceFirst("^flint\\$", "");
		for (String p : invoker ? new String[] {"call", "invoke"} : new String[] {"get", "set", "is"}) {
			if (n.startsWith(p) && n.length() > p.length() && Character.isUpperCase(n.charAt(p.length()))) {
				n = n.substring(p.length());
				return Character.toLowerCase(n.charAt(0)) + n.substring(1);
			}
		}
		return n;
	}

	static boolean isInjector(String desc) {
		return desc.startsWith("Lorg/spongepowered/asm/mixin/injection/") && !desc.endsWith("/At;") && !desc.endsWith("/Slice;") && !desc.endsWith("/Desc;")
			&& !desc.endsWith("/Coerce;") && !desc.endsWith("/Constant;")
			|| desc.startsWith("Lcom/llamalad7/mixinextras/injector/");
	}

	static boolean methodExists(List<String> targets, String sel) {
		String s = sel;
		if (s.startsWith("L") && s.contains(";") && s.indexOf(';') < (s.indexOf('(') < 0 ? Integer.MAX_VALUE : s.indexOf('('))) {
			s = s.substring(s.indexOf(';') + 1);
		}
		String name = s.contains("(") ? s.substring(0, s.indexOf('(')) : s;
		String desc = s.contains("(") ? s.substring(s.indexOf('(')) : null;
		if (name.contains("*") || name.isEmpty()) {
			return true;
		}
		for (String t : targets) {
			ClassInfo c = MC.get(t);
			if (c == null) {
				continue;
			}
			if (desc == null ? c.methodNames.contains(name) : c.methods.contains(name + desc) || desc.endsWith(")") && c.methods.stream().anyMatch(x -> x.startsWith(name + desc))) {
				return true;
			}
		}
		return false;
	}

	/** null when the @At target's owner and member exist (in the owner or its Minecraft supertypes), else why not. */
	static String memberProblem(String target) {
		if (!target.startsWith("L") || !target.contains(";")) {
			return null; // a bare name or a constant: not a member reference
		}
		String owner = target.substring(1, target.indexOf(';'));
		String rest = target.substring(target.indexOf(';') + 1);
		if (!owner.startsWith("net/minecraft/") && !owner.startsWith("com/mojang/")) {
			return null; // Java or a library: not checked
		}
		if (!MC.containsKey(owner)) {
			// A library class (DataFixerUpper, authlib, Brigadier...) isn't in the Minecraft jar: not checked.
			return owner.startsWith("net/minecraft/") ? "no class " + owner : null;
		}
		if (rest.isEmpty()) {
			return null; // @At(NEW) "Lowner;": the class is enough
		}
		boolean field = rest.contains(":");
		String name = field ? rest.substring(0, rest.indexOf(':')) : rest.contains("(") ? rest.substring(0, rest.indexOf('(')) : rest;
		String desc = field ? null : rest.contains("(") ? rest.substring(rest.indexOf('(')) : null;
		Deque<String> todo = new ArrayDeque<>(List.of(owner));
		Set<String> seen = new HashSet<>();
		while (!todo.isEmpty()) {
			ClassInfo c = MC.get(todo.pop());
			if (c == null || !seen.add(c.name)) {
				continue;
			}
			if (field ? c.fields.contains(name) : desc == null ? c.methodNames.contains(name) : c.methods.contains(name + desc)) {
				return null;
			}
			if (c.superName != null) {
				todo.add(c.superName);
			}
			todo.addAll(Arrays.asList(c.interfaces));
		}
		return "no member " + name + (desc != null ? desc : "") + " on " + owner + " or its supertypes";
	}

	static List<Object> list(Object o) {
		if (o == null) {
			return List.of();
		}
		if (o instanceof List<?> l) {
			return new ArrayList<>(l);
		}
		return List.of(o);
	}

	static void readMc(String jar) throws IOException {
		try (ZipFile zip = new ZipFile(jar)) {
			for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
				ZipEntry entry = e.nextElement();
				if (!entry.getName().endsWith(".class")) {
					continue;
				}
				ClassInfo info = new ClassInfo();
				new ClassReader(zip.getInputStream(entry).readAllBytes()).accept(new ClassVisitor(Opcodes.ASM9) {
					@Override public void visit(int v, int access, String name, String sig, String superName, String[] interfaces) {
						info.name = name; info.superName = superName; info.interfaces = interfaces != null ? interfaces : new String[0];
					}
					@Override public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
						info.methods.add(name + desc); info.methodNames.add(name); return null;
					}
					@Override public FieldVisitor visitField(int access, String name, String desc, String sig, Object value) {
						info.fields.add(name); return null;
					}
				}, ClassReader.SKIP_CODE);
				MC.put(info.name, info);
			}
		}
	}
}
