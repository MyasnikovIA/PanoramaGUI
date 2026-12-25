package ru.miacomsoft.parorama;

import java.io.IOException;
import java.nio.file.Path;

/** Конвертер файлов (перенесено из MiSphereConverter). */
public interface FileConverter {
    boolean isConvertible(Path source) throws IOException;

    void convert(Path source, Path target) throws IOException;
}
