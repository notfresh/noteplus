package person.notfresh.noteplus.manager;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 附件文件复制的单测。
 *
 * <p>为什么要有这条:复制笔记时图片/音频必须物理复制一份 ——
 * {@code NoteDbHelper.deleteNote()} 删笔记时会连物理文件一起删,
 * 若副本只存同一份路径引用,源笔记一删,副本的图片就变空图(静默坏数据)。
 */
public class NoteTransferFileTest {

    private static final byte[] CONTENT = "fake-image-bytes".getBytes();

    private File createSourceFile(File dir, String name) throws IOException {
        File src = new File(dir, name);
        try (OutputStream out = new FileOutputStream(src)) {
            out.write(CONTENT);
        }
        return src;
    }

    @Test
    public void copyAttachmentFile_copiesToTargetDir_withNewName() throws IOException {
        File root = new File(System.getProperty("java.io.tmpdir"),
                "notetransfer_test_" + System.nanoTime());
        File srcDir = new File(root, "src");
        assertTrue(srcDir.mkdirs());

        File src = createSourceFile(srcDir, "note_image_123.jpg");
        String newPath = NoteTransfer.copyAttachmentFileTo(new File(root, "note_images"), src.getAbsolutePath());

        assertNotNull(newPath);
        File copied = new File(newPath);
        assertTrue("复制后的文件应存在", copied.exists());
        assertTrue("应落在目标目录下", newPath.contains("note_images"));
        assertTrue("原文件应保留", src.exists());
        assertTrue("新文件名应带副本标记", copied.getName().contains("_copy_"));
        assertTrue("扩展名应保留", copied.getName().endsWith(".jpg"));
    }

    @Test
    public void copyAttachmentFile_copiesContentIdentically() throws IOException {
        File root = new File(System.getProperty("java.io.tmpdir"),
                "notetransfer_test_" + System.nanoTime());
        File srcDir = new File(root, "src");
        assertTrue(srcDir.mkdirs());

        File src = createSourceFile(srcDir, "note_audio_999.m4a");
        String newPath = NoteTransfer.copyAttachmentFileTo(new File(root, "note_audio"), src.getAbsolutePath());

        assertNotNull(newPath);
        byte[] copiedBytes = java.nio.file.Files.readAllBytes(new File(newPath).toPath());
        assertEquals(CONTENT.length, copiedBytes.length);
        assertEquals(new String(CONTENT), new String(copiedBytes));
    }

    @Test
    public void copyAttachmentFile_twice_doesNotOverwriteFirstCopy() throws IOException, InterruptedException {
        File root = new File(System.getProperty("java.io.tmpdir"),
                "notetransfer_test_" + System.nanoTime());
        File srcDir = new File(root, "src");
        assertTrue(srcDir.mkdirs());

        File src = createSourceFile(srcDir, "note_image_1.jpg");
        String first = NoteTransfer.copyAttachmentFileTo(new File(root, "note_images"), src.getAbsolutePath());
        Thread.sleep(5);   // 文件名带毫秒时间戳,给点间隔确保两次不同
        String second = NoteTransfer.copyAttachmentFileTo(new File(root, "note_images"), src.getAbsolutePath());

        assertNotNull(first);
        assertNotNull(second);
        assertTrue("两次复制应产生不同文件(不能互相覆盖)", !first.equals(second));
        assertTrue(new File(first).exists());
        assertTrue(new File(second).exists());
    }

    @Test
    public void copyAttachmentFile_missingSource_returnsNull() {
        File root = new File(System.getProperty("java.io.tmpdir"),
                "notetransfer_test_" + System.nanoTime());
        String newPath = NoteTransfer.copyAttachmentFileTo(new File(root, "note_images"),
                new File(root, "not-exist.jpg").getAbsolutePath());
        assertEquals(null, newPath);
    }

    @Test
    public void copyAttachmentFile_nullPath_returnsNull() {
        assertEquals(null, NoteTransfer.copyAttachmentFileTo(null, null));
    }
}
