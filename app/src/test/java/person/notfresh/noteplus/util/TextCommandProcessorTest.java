package person.notfresh.noteplus.util;

import org.junit.Test;
import static org.junit.Assert.*;

public class TextCommandProcessorTest {

    @Test
    public void processNewlines_null_returnsNull() {
        assertNull(TextCommandProcessor.processNewlines(null));
    }

    @Test
    public void processNewlines_empty_returnsEmpty() {
        assertEquals("", TextCommandProcessor.processNewlines(""));
    }

    @Test
    public void processNewlines_plainText_unchanged() {
        assertEquals("普通文本", TextCommandProcessor.processNewlines("普通文本"));
    }

    @Test
    public void processNewlines_threeCharCommand_becomesNewline() {
        assertEquals("今天\n去公园", TextCommandProcessor.processNewlines("今天换行符去公园"));
    }

    @Test
    public void processNewlines_twoCharCommand_becomesNewline() {
        assertEquals("今天\n去公园", TextCommandProcessor.processNewlines("今天换行去公园"));
    }

    @Test
    public void processNewlines_multipleOccurrences_allBecomeNewlines() {
        assertEquals("A\nB\nC", TextCommandProcessor.processNewlines("A换行符B换行C"));
    }

    @Test
    public void processNewlines_consecutiveCommands_becomeMultipleNewlines() {
        assertEquals("\n\n", TextCommandProcessor.processNewlines("换行换行符"));
    }

    @Test
    public void processNewlines_nonConsecutiveChars_notTriggered() {
        // "不 换 行 符 号"（带空格）中 换/行/符 不连续，命令不触发，原样输出。
        assertEquals("不 换 行 符 号", TextCommandProcessor.processNewlines("不 换 行 符 号"));
    }

    @Test
    public void processNewlines_commandAtStart_becomesLeadingNewline() {
        assertEquals("\n今天", TextCommandProcessor.processNewlines("换行符今天"));
    }

    @Test
    public void processNewlines_singleBackslash_escapesCommand() {
        assertEquals("今天\\换行符去公园", TextCommandProcessor.processNewlines("今天\\换行符去公园"));
    }

    @Test
    public void processNewlines_doubleBackslash_escapesOneAndTriggers() {
        // 输入 "今天\\换行符去公园"（两个反斜杠 + 命令）：
        // 第一个 \ 进入转义态并 append，第二个 \ 作为"被转义字符"原样 append，
        // 之后 escape 复位；换行符 命令正常匹配为 \n。
        // 输出 = 今天 + \\ + \n + 去公园（2 个反斜杠 + LF）。
        assertEquals("今天\\\\\n去公园", TextCommandProcessor.processNewlines("今天\\\\换行符去公园"));
    }

    @Test
    public void processNewlines_tripleBackslash_escapesOneBackslashAndCommand() {
        assertEquals("今天\\\\\\换行符去公园",
            TextCommandProcessor.processNewlines("今天\\\\\\换行符去公园"));
    }
}