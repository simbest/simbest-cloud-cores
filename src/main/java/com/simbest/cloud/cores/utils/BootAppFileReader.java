/*
 * 版权所有 © 北京晟壁科技有限公司 2008-2027。保留一切权利!
 */
package com.simbest.cloud.cores.utils;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.text.StrJoiner;
import com.simbest.cloud.cores.exception.Exceptions;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.Assert;
import org.springframework.util.ResourceUtils;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 用途：读取Boot项目Classpath路径下的文件
 * 作者: lishuyi
 * 时间: 2018/8/2  21:13
 */
@Slf4j
public class BootAppFileReader {

    /**
     * 读取文件并转换为BufferedReader
     *
     * @param filepath
     * @return BufferedReader
     */
    public static BufferedReader getClasspathFile(String filepath) {
        InputStream inputStream = openClasspathStream(filepath);
        Assert.notNull(inputStream,
                String.format("严重错误：请注意读取配置文件%s失败！", normalizePath(filepath)));
        return new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
    }

    /**
     * 规范化资源路径：去掉 classpath: 前缀和开头的 /，兼容调用方传入带前缀的路径
     *
     * @param filepath
     * @return 规范化后的路径
     */
    private static String normalizePath(String filepath) {
        Assert.hasText(filepath, "文件路径不能为空");
        if (filepath.startsWith(ResourceUtils.CLASSPATH_URL_PREFIX)) {
            filepath = filepath.substring(ResourceUtils.CLASSPATH_URL_PREFIX.length());
        }
        while (filepath.startsWith("/")) {
            filepath = filepath.substring(1);
        }
        return filepath;
    }

    /**
     * 打开classpath资源流，依次尝试：线程上下文类加载器、本类类加载器、文件系统。
     * 线程上下文类加载器方式在jar（含Spring Boot嵌套jar）和磁盘解压目录下都可用。
     *
     * @param filepath
     * @return 资源流，找不到时返回 null
     */
    private static InputStream openClasspathStream(String filepath) {
        String path = normalizePath(filepath);
        InputStream inputStream = null;
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        if (contextClassLoader != null) {
            inputStream = contextClassLoader.getResourceAsStream(path);
        }
        if (inputStream == null) {
            inputStream = BootAppFileReader.class.getClassLoader().getResourceAsStream(path);
        }
        if (inputStream == null) {
            // 兼容原有按文件系统加载的用法（部分环境资源在磁盘目录下）
            try {
                inputStream = new FileInputStream(ResourceUtils.getFile(ResourceUtils.CLASSPATH_URL_PREFIX + path));
            } catch (Exception ignore) {
                // 找不到资源时交由调用方统一断言
            }
        }
        return inputStream;
    }

    /**
     * 读取文件
     *
     * @param filepath
     * @return File
     */
    public static File getClasspathFileToFile(String filepath) {
        String path = normalizePath(filepath);
        try {
            return ResourceUtils.getFile(ResourceUtils.CLASSPATH_URL_PREFIX + path);
        } catch (IOException e) {
            // jar（含Spring Boot嵌套jar）内资源无法直接转为File，复制到临时文件
            InputStream inputStream = openClasspathStream(path);
            Assert.notNull(inputStream, String.format("严重错误：请注意读取配置文件%s失败！", path));
            try (InputStream in = inputStream) {
                File dir = new File(System.getProperty("user.home"));
                File tmpFile = FileUtil.createTempFile(dir);
                FileUtil.writeFromStream(in, tmpFile);
                tmpFile.deleteOnExit();
                return tmpFile;
            } catch (IOException e1) {
                Exceptions.printException(e1);
                throw new IllegalStateException(String.format("严重错误：请注意读取配置文件%s失败！", path), e1);
            }
        }
    }

    /**
     * 读取文件并转换为字符串
     *
     * @param filepath
     * @return String
     */
    public static String getClasspathFileToString(String filepath) {
        try (BufferedReader bufferedReader = getClasspathFile(filepath)) {
            List<String> lines = bufferedReader.lines().collect(Collectors.toList());
            return StrJoiner.of("\n").append(lines).toString();
        } catch (IOException e) {
            Exceptions.printException(e);
            throw new IllegalStateException(String.format("严重错误：请注意读取配置文件%s失败！", filepath), e);
        }
    }


    /**
     * 读取jar包中的文件并转换为BufferedReader
     *
     * @param filepath
     * @return BufferedReader
     */
    public static BufferedReader getClasspathFileJar(String filepath) {
        // 统一走getClasspathFile：其优先使用线程上下文类加载器读取，jar和解压目录下均可用
        return getClasspathFile(filepath);
    }
}
