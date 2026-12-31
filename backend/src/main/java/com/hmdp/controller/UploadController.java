package com.hmdp.controller;

import com.hmdp.dto.Result;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

@RestController
@RequestMapping("upload")
public class UploadController {
    private final Path root = Paths.get(SystemConstants.IMAGE_UPLOAD_DIR).toAbsolutePath().normalize();

    private String prefix() {
        return "blogs/" + UserHolder.getUser().getId() + "/";
    }

    @PostMapping("blog")
    public Result uploadImage(@RequestParam("file") MultipartFile image) {
        if (image.isEmpty() || image.getSize() > 5 * 1024 * 1024) return Result.fail("请上传 5 MB 以内的图片");
        try (java.io.InputStream raw = image.getInputStream();
             ImageInputStream input = ImageIO.createImageInputStream(raw)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return Result.fail("无法识别图片");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!Arrays.asList("jpeg", "png").contains(format)
                        || (long)reader.getWidth(0) * reader.getHeight(0) > 12000000) {
                    return Result.fail("仅支持 1200 万像素以内的 JPG 或 PNG");
                }
                String name = prefix() + UUID.randomUUID() + "." + format;
                Path path = root.resolve(name);
                Files.createDirectories(path.getParent());
                if (!ImageIO.write(reader.read(0), format, path.toFile())) return Result.fail("图片转换失败");
                return Result.ok("/" + name);
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException e) {
            return Result.fail("图片上传失败，请检查文件与目录权限");
        }
    }

    @DeleteMapping("/blog")
    public Result deleteBlogImg(@RequestParam("name") String name) throws IOException {
        String own = "/imgs/" + prefix();
        if (!name.startsWith(own) || !name.substring(own.length()).matches("[0-9a-f-]{36}[.](jpeg|png)")) {
            return Result.fail("只能删除自己上传的图片");
        }
        Files.deleteIfExists(root.resolve(name.substring(6)));
        return Result.ok();
    }
}
