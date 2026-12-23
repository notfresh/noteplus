package person.notfresh.noteplus.util;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;

/**
 * 功能回归:「¥ 花费」按钮的接线不能被改坏。
 *
 * <p><b>为什么要有这个测试</b>:1.9 版启动白屏,根因是
 * {@code btnToggleCost} 的 {@code findViewById} 挪到了 onCreate 更靠后的位置,
 * 而 {@code initGoalChip()} 早就调用完了 —— 按钮拿到 null,
 * {@code setOnClickListener} 直接 NPE。
 *
 * <p>{@link InitOrderAuditTest} 查的是「顺序对不对」,这个查的是
 * 「接线还在不在」—— 按钮的赋值、点击监听、文案更新三样都得在。
 * 两者互补:一个防顺序错,一个防功能被拆散。
 */
public class CostButtonWiringTest {

    private static final String MAIN_ACTIVITY =
            "../app/src/main/java/person/notfresh/noteplus/MainActivity.java";

    private String source() throws IOException {
        return new String(Files.readAllBytes(
                new File(MAIN_ACTIVITY).toPath()), StandardCharsets.UTF_8);
    }

    /**
     * btnToggleCost 的 findViewById 必须和它的初始化在同一个方法里。
     *
     * <p>「同一个方法」是硬要求 —— 拆开就会出现「赋值在 A 方法、
     * 使用在 B 方法」的顺序坑,1.9 就是这么翻车的。
     */
    @Test
    public void findViewById_livesInSameMethodAsItsUsage() throws IOException {
        String src = source();

        int assignIdx = src.indexOf("btnToggleCost = findViewById(");
        assertTrue("找不到 btnToggleCost 的 findViewById", assignIdx > 0);

        String method = enclosingMethod(src, assignIdx);
        assertTrue("btnToggleCost 的赋值不在任何方法里", method != null);

        String body = methodBody(src, method);

        // 赋值之后,这个方法里必须有它的使用
        int useIdx = body.indexOf("btnToggleCost.setOnClickListener(");
        assertTrue(method + "() 里没有 btnToggleCost.setOnClickListener —— "
                + "按钮点了没反应", useIdx > 0);

        // 而且使用必须在赋值之后
        int inBodyAssign = body.indexOf("btnToggleCost = findViewById(");
        assertTrue(method + "() 里找不到 btnToggleCost 的赋值", inBodyAssign > 0);
        assertTrue(method + "() 里赋值在使用之后 —— 顺序反了,会 NPE",
                inBodyAssign < useIdx);
    }

    /**
     * 按钮文案更新必须在,不然展开/收起时文案不变。
     */
    @Test
    public void buttonLabel_isUpdatedFromState() throws IOException {
        String src = source();
        assertTrue("找不到 updateToggleCostButton()",
                src.contains("void updateToggleCostButton()"));
        assertTrue("updateToggleCostButton() 没有更新按钮文案",
                src.contains("btnToggleCost.setText("));
        assertTrue("按钮文案没有跟着状态走",
                src.contains("costRowToggle.buttonLabel()"));
    }

    // ==================== 辅助 ====================

    /**
     * 找某个偏移量所在的方法名。
     */
    private String enclosingMethod(String src, int offset) {
        Pattern p = Pattern.compile(
                "(?m)^    (?:private|public|protected)[\\w.<>\\[\\], ]+? (\\w+)\\s*\\([^)]*\\)\\s*\\{");
        Matcher m = p.matcher(src);
        String found = null;
        while (m.find()) {
            if (m.start() > offset) {
                break;
            }
            found = m.group(1);
        }
        return found;
    }

    /**
     * 取某个方法的方法体。
     */
    private String methodBody(String src, String method) {
        Pattern p = Pattern.compile(
                "(?m)^    (?:private|public|protected)[\\w.<>\\[\\], ]+? " + Pattern.quote(method)
                        + "\\s*\\([^)]*\\)\\s*\\{");
        Matcher m = p.matcher(src);
        if (!m.find()) {
            return "";
        }
        int start = m.end();
        int depth = 0;
        for (int i = start - 1; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return src.substring(start, i);
                }
            }
        }
        return src.substring(start);
    }
}
