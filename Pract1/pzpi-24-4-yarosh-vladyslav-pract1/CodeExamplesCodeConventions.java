// В.9. Імпорти класів стандартної бібліотеки.
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Приклади оформлення Java-коду для практичного завдання № 1. */
public final class CodeExamplesCodeConventions {
  private CodeExamplesCodeConventions() {}

  // В.1. Приклад оформлення класу.
  public static final class Task {
    private final long id;
    private final String title;

    public Task(long id, String title) {
      this.id = id;
      this.title = title;
    }

    public long getId() {
      return id;
    }

    public String getTitle() {
      return title;
    }
  }

  // В.2. Метод до рефакторинґу. Щільний запис наведено навмисно.
  static final class BeforeFormatting {
    boolean hasTasks(int taskCount){
      if(taskCount>0){return true;}
      return false;
    }
  }

  static final class TaskService {
    // В.4. Іменування константи, методу та параметра.
    private static final int MAX_ACTIVE_TASKS = 20;
    private final List<Task> tasks = new ArrayList<>();

    // В.3. Метод після форматування та спрощення умови.
    boolean hasTasks(int taskCount) {
      return taskCount > 0;
    }

    // В.6. Javadoc до методу з прикладу В.4.
    /**
     * Перевіряє, чи можна додати нове активне завдання.
     *
     * @param activeTaskCount поточна кількість активних завдань
     * @return {@code true}, якщо ліміт ще не досягнуто
     */
    public boolean canAddTask(int activeTaskCount) {
      return activeTaskCount < MAX_ACTIVE_TASKS;
    }

    // В.7. Розподіл відповідальності між класом Task і сервісом.
    Optional<Task> findTaskById(long taskId) {
      return tasks.stream()
          .filter(task -> task.getId() == taskId)
          .findFirst();
    }

    Task addTask(long taskId, String title) {
      if (taskId <= 0) {
        throw new IllegalArgumentException("Ідентифікатор має бути додатним.");
      }

      String normalizedTitle = normalizeTitle(title);
      if (normalizedTitle.isEmpty()) {
        throw new IllegalArgumentException("Назва завдання порожня.");
      }
      if (findTaskById(taskId).isPresent()) {
        throw new IllegalArgumentException("Такий ідентифікатор уже використано.");
      }
      if (tasks.stream().anyMatch(task -> task.getTitle().equals(normalizedTitle))) {
        throw new IllegalArgumentException("Завдання з такою назвою вже існує.");
      }
      if (!canAddTask(tasks.size())) {
        throw new IllegalStateException("Досягнуто ліміту активних завдань.");
      }

      Task task = new Task(taskId, normalizedTitle);
      tasks.add(task);
      return task;
    }

    // В.5. Коментар, що пояснює причину рішення.
    private String normalizeTitle(String title) {
      Objects.requireNonNull(title, "Потрібно вказати назву завдання.");
      // Пробіли по краях назви не мають впливати на пошук дублікатів.
      return title.strip();
    }
  }

  public static void main(String[] args) {
    TaskService service = new TaskService();
    service.addTask(1, "  Підготувати презентацію  ");
    Task task = service.findTaskById(1).orElseThrow();

    System.out.println("Завдання №" + task.getId() + ": " + task.getTitle());
  }
}

/*
В.8. Модульне тестування за допомогою JUnit 5
Лістинг для додатка В. Для запуску тестів збережіть фрагмент нижче
у файлі TaskServiceTest.java в проєкті з підключеним JUnit 5.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TaskServiceTest {
  private final CodeExamplesCodeConventions.TaskService service =
      new CodeExamplesCodeConventions.TaskService();

  @Test
  void hasTasksReturnsSameResultBeforeAndAfterRefactoring() {
    var before = new CodeExamplesCodeConventions.BeforeFormatting();

    assertFalse(before.hasTasks(0));
    assertFalse(service.hasTasks(0));
    assertTrue(before.hasTasks(1));
    assertTrue(service.hasTasks(1));
  }

  @Test
  void canAddTaskRejectsCountAtTheLimit() {
    assertTrue(service.canAddTask(19));
    assertFalse(service.canAddTask(20));
    assertFalse(service.canAddTask(21));
  }

  @Test
  void findTaskByIdReturnsTheSavedTask() {
    service.addTask(1, "  Підготувати звіт  ");

    var task = service.findTaskById(1).orElseThrow();

    assertEquals(1L, task.getId());
    assertEquals("Підготувати звіт", task.getTitle());
  }

  @Test
  void findTaskByIdReturnsEmptyForUnknownId() {
    service.addTask(1, "Підготувати звіт");

    assertTrue(service.findTaskById(2).isEmpty());
  }

  @Test
  void addTaskRejectsDuplicateTitleWithExtraSpaces() {
    service.addTask(1, "Підготувати звіт");

    assertThrows(
        IllegalArgumentException.class,
        () -> service.addTask(2, "  Підготувати звіт  "));
    assertTrue(service.findTaskById(2).isEmpty());
  }

  @Test
  void addTaskRejectsDuplicateId() {
    service.addTask(1, "Підготувати звіт");

    assertThrows(IllegalArgumentException.class, () -> service.addTask(1, "Зробити слайди"));
  }

  @Test
  void addTaskRejectsBlankTitle() {
    assertThrows(IllegalArgumentException.class, () -> service.addTask(1, "   "));
  }

  @Test
  void addTaskRejectsTwentyFirstTask() {
    for (int id = 1; id <= 20; id++) {
      service.addTask(id, "Завдання " + id);
    }

    assertThrows(IllegalStateException.class, () -> service.addTask(21, "Зайве завдання"));
    assertTrue(service.findTaskById(21).isEmpty());
  }
}
*/

/*
В.10. Налаштування перевірки імен методів у Checkstyle
Збережіть XML нижче як checkstyle.xml, щоб використати його у Checkstyle.

<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE module PUBLIC "-//Checkstyle//DTD Checkstyle Configuration 1.3//EN"
    "https://checkstyle.org/dtds/configuration_1_3.dtd">
<module name="Checker">
  <module name="TreeWalker">
    <module name="MethodName"/>
  </module>
</module>
*/
