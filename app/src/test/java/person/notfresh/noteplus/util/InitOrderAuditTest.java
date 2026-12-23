package person.notfresh.noteplus.util;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 静态自检:控件字段的「先赋值后使用」。
 *
 * <p><b>为什么要有这个测试</b>:1.9 版白屏就是初始化顺序反了 ——
 * {@code onCreate} 里先调 {@code initGoalChip()},而它内部用的
 * {@code btnToggleCost} 那时还是 null(赋值在 onCreate 更靠后的位置),
 * 于是 {@code btnToggleCost.setOnClickListener(...)} → NPE → 启动即崩。
 *
 * <p>编译期查不出这类问题(全是合法的 Java),只有跑起来才炸。
 *
 * <p><b>检查什么</b>:把 onCreate 当成一条按顺序执行的语句流:
 * <ol>
 *   <li>遇到 {@code field = findViewById(...)} → field 进入「已赋值」集合</li>
 *   <li>遇到 {@code someMethod();} → 递归算出这个方法<b>用到的</b>字段
 *       (方法内部赋值过的、以及它调用的方法里赋值过的,都不算)</li>
 *   <li>这些字段必须都已经在「已赋值」集合里,否则报警</li>
 * </ol>
 *
 * <p>这样「onCreate 靠后赋值、靠前调用」就会被抓出来 ——
 * 正是 1.9 那个 bug 的形态。
 *
 * <p><b>为什么值得写</b>:这类 bug 一次白屏,用户装完开不了 app。
 * 比等崩溃栈回传更快发现。
 */
public class InitOrderAuditTest {

    /** MainActivity 源码(测试运行时的工作目录是模块目录 app/,所以往上一级)。 */
    private static final String MAIN_ACTIVITY =
            "../app/src/main/java/person/notfresh/noteplus/MainActivity.java";

    /** 源码根目录(相对模块目录)。 */
    private static final String SOURCE_ROOT = "../app/src/main/java";

    /** View 上的 setter —— 出现在这里说明那个字段被当成控件用了。 */
    private static final String VIEW_SETTERS =
            "setOnClickListener|setText|setVisibility|setAdapter|setOnItemClickListener|"
                    + "setOnCheckedChangeListener|setChecked|setImageResource|setImageDrawable|"
                    + "requestFocus|setSelection|setTextColor|setHint";

    /** 源码缓存 + 方法体缓存。 */
    private String src;
    private final Map<String, String> methodBodies = new HashMap<>();

    @Test
    public void mainActivity_exists() {
        File f = new File(MAIN_ACTIVITY);
        assertTrue("找不到 " + MAIN_ACTIVITY + "(测试的工作目录不对)", f.exists());
    }

    /**
     * onCreate 里调用的方法,不能用到「调用之后才赋值」的字段。
     */
    @Test
    public void controlsUsedInMethod_areAssignedBeforeCall() throws IOException {
        src = new String(Files.readAllBytes(
                new File(MAIN_ACTIVITY).toPath()), StandardCharsets.UTF_8);

        String onCreate = bodyOf("onCreate");
        assertTrue("找不到 onCreate 方法体", onCreate != null);

        // 字段自带初始化器的(final X f = new X();),在对象构造时就绪,不用等赋值
        Set<String> assigned = new HashSet<>(fieldsWithInitializer());

        List<String> problems = new ArrayList<>();

        String[] lines = onCreate.split("\r?\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];

            // 1) 赋值点
            Matcher asg = Pattern.compile("(\\w+)\\s*=\\s*findViewById\\(").matcher(line);
            while (asg.find()) {
                assigned.add(asg.group(1));
            }

            // 2) 调用点(本类的无参私有方法)
            Matcher call = Pattern.compile("(?m)^\\s*(\\w+)\\s*\\(\\s*\\)\\s*;").matcher(line);
            while (call.find()) {
                String method = call.group(1);
                if (isKeyword(method)) {
                    continue;
                }
                String body = bodyOf(method);
                if (body == null) {
                    continue;   // 不是本类方法
                }
                Set<String> used = fieldsUsedWithoutInternalAssignment(method);
                for (String field : used) {
                    if (!assigned.contains(field)) {
                        problems.add(String.format(
                                "onCreate 第 %d 行调用 %s(),但 %s 此时还没赋值 —— NPE",
                                i + 1, method, field));
                    }
                }
            }
        }

        if (!problems.isEmpty()) {
            StringBuilder sb = new StringBuilder("控件初始化顺序有问题(会在运行时 NPE):\n");
            for (String p : problems) {
                sb.append("  - ").append(p).append('\n');
            }
            fail(sb.toString());
        }
    }

    /**
     * 检查:源码里不能混用 CRLF 和裸 LF。
     *
     * <p>混行尾会让用 LF 写的脚本把代码插到行中间 —— 1.9 版就是这么把
     * {@code btnToggleCost = findViewById(...)} 塞进了上一行末尾,
     * 看着像对、跑起来就崩。
     */
    @Test
    public void noMixedLineEndings() throws IOException {
        File root = new File(SOURCE_ROOT);
        List<String> bad = new ArrayList<>();
        collectMixedEol(root, bad);
        if (!bad.isEmpty()) {
            StringBuilder sb = new StringBuilder("这些文件混用了 CRLF 和裸 LF:\n");
            for (String b : bad) {
                sb.append("  - ").append(b).append('\n');
            }
            fail(sb.toString());
        }
    }

    // ==================== 辅助 ====================

    /**
     * 方法 X 用到、但 X 内部(或 X 调用的方法内部)没有赋值的字段。
     *
     * <p>「内部赋值过」的不算 —— 因为调用 X 时那些已经就绪。
     *
     * <p><b>注意</b>:null 检查只认 X <b>自己</b>方法体内的,不算被调用方法里的。
     * 被调用方法做 null 检查只能保护它自己那一处,保护不了 X 里直接
     * {@code btnX.setOnClickListener(...)} 的那一行 —— 1.9 崩的就是这种。
     */
    private Set<String> fieldsUsedWithoutInternalAssignment(String method) {
        Set<String> internal = internalAssignments(method);
        Set<String> nullChecked = ownNullCheckedFields(method);
        Set<String> used = new HashSet<>();
        Matcher m = Pattern.compile("\\b(\\w+)\\.(?:" + VIEW_SETTERS + ")\\(")
                .matcher(bodyOf(method));
        while (m.find()) {
            String field = m.group(1);
            if (!internal.contains(field) && !nullChecked.contains(field)) {
                used.add(field);
            }
        }
        return used;
    }

    /**
     * 方法<b>自己</b>体内做过 null 检查的字段。
     *
     * <p>不递归进被调用的方法 —— 那里的 null 检查管不到本方法自己的解引用。
     */
    private Set<String> ownNullCheckedFields(String method) {
        Set<String> out = new HashSet<>();
        String body = bodyOf(method);
        if (body == null) {
            return out;
        }
        Matcher nc = Pattern.compile("\\b(\\w+)\\s*(!=|==)\\s*null").matcher(body);
        while (nc.find()) {
            out.add(nc.group(1));
        }
        return out;
    }

    /**
     * 带初始化器的字段(final X f = new X();)—— 对象构造时就绪。
     */
    private Set<String> fieldsWithInitializer() {
        Set<String> out = new HashSet<>();
        Matcher m = Pattern.compile(
                "(?m)^    private\\s+(?:final\\s+)?[\\w.<>\\[\\]]+\\s+(\\w+)\\s*=\\s*new\\s")
                .matcher(src);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    /**
     * 方法内部(含它调用的方法)赋过值的所有字段。
     */
    private Set<String> internalAssignments(String method) {
        Set<String> out = new HashSet<>();
        collectAssignments(method, out, new HashSet<String>());
        return out;
    }

    private void collectAssignments(String method, Set<String> out, Set<String> visiting) {
        if (method == null || !visiting.add(method)) {
            return;
        }
        String body = bodyOf(method);
        if (body == null) {
            return;
        }
        Matcher asg = Pattern.compile("(\\w+)\\s*=\\s*findViewById\\(").matcher(body);
        while (asg.find()) {
            out.add(asg.group(1));
        }
        // 递归看它调了哪些方法
        Matcher call = Pattern.compile("(?m)^\\s*(\\w+)\\s*\\(\\s*\\)\\s*;").matcher(body);
        while (call.find()) {
            String callee = call.group(1);
            if (isKeyword(callee)) {
                continue;
            }
            collectAssignments(callee, out, visiting);
        }
    }

    /**
     * 取方法体源码(不含大括号)。不是本类方法返回 null。
     */
    private String bodyOf(String method) {
        if (methodBodies.containsKey(method)) {
            return methodBodies.get(method);
        }
        String result = null;
        Pattern p = Pattern.compile(
                "(?m)^    (?:private|public|protected)[\\w.<>\\[\\], ]+? " + Pattern.quote(method)
                        + "\\s*\\([^)]*\\)\\s*\\{");
        Matcher m = p.matcher(src);
        if (m.find()) {
            int start = m.end();
            int end = findMethodEnd(src, start - 1);
            result = src.substring(start, end);
        }
        methodBodies.put(method, result);
        return result;
    }

    private boolean isKeyword(String s) {
        return "if".equals(s) || "for".equals(s) || "while".equals(s)
                || "switch".equals(s) || "catch".equals(s) || "return".equals(s)
                || "else".equals(s) || "do".equals(s) || "try".equals(s)
                || "synchronized".equals(s) || "assert".equals(s);
    }

    /**
     * 从 '{' 开始,配平括号找到方法体结束位置。
     */
    private int findMethodEnd(String src, int braceStart) {
        int depth = 0;
        for (int i = braceStart; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return src.length();
    }

    private void collectMixedEol(File dir, List<String> bad) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File f : children) {
            if (f.isDirectory()) {
                collectMixedEol(f, bad);
            } else if (f.getName().endsWith(".java")) {
                byte[] bytes;
                try {
                    bytes = Files.readAllBytes(f.toPath());
                } catch (IOException e) {
                    continue;
                }
                int crlf = 0;
                int lf = 0;
                for (int i = 0; i < bytes.length; i++) {
                    if (bytes[i] == '\n') {
                        if (i > 0 && bytes[i - 1] == '\r') {
                            crlf++;
                        } else {
                            lf++;
                        }
                    }
                }
                if (crlf > 0 && lf > 0) {
                    bad.add(f.getPath().replace(SOURCE_ROOT + "/", "")
                            + " (CRLF=" + crlf + " 裸LF=" + lf + ")");
                }
            }
        }
    }
}
