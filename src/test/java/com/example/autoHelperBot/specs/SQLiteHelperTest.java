package com.example.autoHelperBot.specs;

import com.example.autoHelperBot.config.AppProperties;
import com.example.autoHelperBot.specs.SQLiteHelper.RequestRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Тесты локального хранилища SQLite.
 *
 * <p>Покрывают как минимум четыре дефекта исходной версии:
 * <ol>
 *   <li>схема БД больше не нужна в виде закоммиченного файла — таблицы
 *       создаются автоматически (тесты работают на пустом временном каталоге);</li>
 *   <li>чтение порога на пустой таблице не падает, а возвращает «пусто»;</li>
 *   <li>{@code /requests} возвращает действительно последние записи;</li>
 *   <li>параллельная запись из нескольких потоков не теряет данные
 *       (раньше использовалось одно общее JDBC-соединение).</li>
 * </ol>
 *
 * <p>Каждый тест получает собственную БД во временном каталоге JUnit
 * ({@link TempDir}), поэтому тесты не зависят друг от друга.
 */
class SQLiteHelperTest {

    @TempDir
    Path tempDir;

    /**
     * Создаёт хранилище на отдельном файле.
     *
     * @param fileName имя файла БД внутри временного каталога
     * @return готовый к работе экземпляр
     */
    private SQLiteHelper newHelper(String fileName) {
        // mileageCheck = null -> AppProperties подставит значения по умолчанию.
        return new SQLiteHelper(new AppProperties(tempDir.resolve(fileName).toString(), null));
    }

    @Test
    @DisplayName("Схема создаётся автоматически: запись работает на чистой БД")
    void createsSchemaAutomatically() {
        SQLiteHelper helper = newHelper("schema.db");

        helper.logRequest("@user", "start", "01-01-2024 10:00:00");

        assertThat(helper.selectLastRequests(10)).hasSize(1);
    }

    @Test
    @DisplayName("Пустые таблицы порогов не приводят к ошибке")
    void returnsEmptyThresholdWhenTableIsEmpty() {
        SQLiteHelper helper = newHelper("empty.db");

        assertThat(helper.selectLatestEngineThreshold()).isEmpty();
        assertThat(helper.selectLatestTransmissionThreshold()).isEmpty();
    }

    @Test
    @DisplayName("Сохраняется и читается последний порог замены масла")
    void readsLatestThresholds() {
        SQLiteHelper helper = newHelper("thresholds.db");

        helper.insertEngine("10000", "18000", "01-01-2024 10:00:00");
        helper.insertTransmission("10000", "70000", "01-01-2024 10:00:00");
        // Более свежая запись должна перекрыть предыдущую.
        helper.insertEngine("12000", "20000", "02-01-2024 10:00:00");

        assertThat(helper.selectLatestEngineThreshold()).hasValue(20000);
        assertThat(helper.selectLatestTransmissionThreshold()).hasValue(70000);
    }

    @Test
    @DisplayName("Некорректное значение порога в БД не роняет чтение")
    void ignoresNonNumericThreshold() {
        SQLiteHelper helper = newHelper("bad-threshold.db");
        helper.insertEngine("10000", "не число", "01-01-2024 10:00:00");

        assertThat(helper.selectLatestEngineThreshold()).isEmpty();
    }

    @Test
    @DisplayName("/requests возвращает именно последние записи, а не предпоследние")
    void returnsLastRequestsNewestFirst() {
        SQLiteHelper helper = newHelper("requests.db");
        for (int i = 1; i <= 7; i++) {
            helper.logRequest("@user" + i, "start", "0" + i + "-01-2024 10:00:00");
        }

        List<RequestRecord> last = helper.selectLastRequests(5);

        assertThat(last).hasSize(5);
        // Первая запись в ответе — самая свежая (id = 7).
        assertThat(last.get(0).id()).isEqualTo(7);
        assertThat(last.get(0).userName()).isEqualTo("@user7");
        assertThat(last.get(4).id()).isEqualTo(3);
    }

    @Test
    @DisplayName("Ограничение выборки не может быть меньше единицы")
    void enforcesMinimumLimit() {
        SQLiteHelper helper = newHelper("limit.db");
        helper.logRequest("@user", "start", "01-01-2024 10:00:00");

        assertThat(helper.selectLastRequests(0)).hasSize(1);
    }

    @Test
    @DisplayName("Параллельная запись из нескольких потоков не теряет строки")
    void supportsConcurrentWrites() throws Exception {
        SQLiteHelper helper = newHelper("concurrent.db");
        int threads = 4;
        int writesPerThread = 25;

        ExecutorService executor = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                final int threadIndex = t;
                tasks.add(() -> {
                    for (int i = 0; i < writesPerThread; i++) {
                        helper.logRequest("@thread" + threadIndex, "cmd" + i, "01-01-2024 10:00:00");
                    }
                    return null;
                });
            }
            for (Future<Void> future : executor.invokeAll(tasks)) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(helper.selectLastRequests(threads * writesPerThread))
                .hasSize(threads * writesPerThread);
    }

    @Test
    @DisplayName("Каталог для файла БД создаётся автоматически")
    void createsParentDirectory() {
        String nested = tempDir.resolve("nested/dir/db.sqlite").toString();

        SQLiteHelper helper = new SQLiteHelper(new AppProperties(nested, null));
        helper.logRequest("@user", "start", "01-01-2024 10:00:00");

        assertThat(tempDir.resolve("nested/dir")).exists();
        assertThat(helper.selectLastRequests(1)).hasSize(1);
    }
}
