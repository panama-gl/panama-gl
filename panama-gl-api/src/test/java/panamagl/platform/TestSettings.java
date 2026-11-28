package panamagl.platform;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class TestSettings {
  static final String P = "panamagl.test.setting";
  static final String V = "PANAMAGL_TEST_SETTING";

  @Rule
  public TemporaryFolder tmp = new TemporaryFolder();

  Map<String, String> env = new HashMap<>();
  List<String> warnings = new ArrayList<>();
  Function<String, String> previousEnvironment;
  Consumer<String> previousWarnings;

  @Before
  public void before() {
    previousEnvironment = Settings.environment;
    previousWarnings = Settings.warnings;
    Settings.environment = env::get;
    Settings.warnings = warnings::add;
    System.clearProperty(P);
  }

  @After
  public void after() {
    Settings.environment = previousEnvironment;
    Settings.warnings = previousWarnings;
    System.clearProperty(P);
  }

  @Test
  public void propertyBeforeEnvironment() {
    assertTrue(Settings.get(P, V).isEmpty());

    env.put(V, " egl ");
    assertEquals(new Settings.Value("egl", V), Settings.get(P, V).get());

    System.setProperty(P, "linux");
    assertEquals(new Settings.Value("linux", "-D" + P), Settings.get(P, V).get());
  }

  @Test
  public void blankCountsAsUnset() {
    env.put(V, "  ");
    System.setProperty(P, "");
    assertTrue(Settings.get(P, V).isEmpty());
    assertTrue(Settings.env(V).isEmpty());
  }

  @Test
  public void choiceIgnoresCaseAndRejectsUnknownValues() {
    Map<String, Integer> choices = Map.of("one", 1, "two", 2);
    assertEquals(Integer.valueOf(0), Settings.choice(P, V, 0, choices));

    env.put(V, "TWO");
    assertEquals(Integer.valueOf(2), Settings.choice(P, V, 0, choices));

    env.put(V, "three");
    try {
      Settings.choice(P, V, 0, choices);
      fail();
    } catch (IllegalArgumentException e) {
      // names the value, where it comes from, and the valid ones
      assertTrue(e.getMessage(), e.getMessage().contains("'three'"));
      assertTrue(e.getMessage(), e.getMessage().contains(V));
      assertTrue(e.getMessage(), e.getMessage().contains("[one, two]"));
    }
  }

  @Test
  public void fileGivenExplicitlyButMissingIsReported() throws Exception {
    Path exists = tmp.newFile("lib.so").toPath();
    Path missing = tmp.getRoot().toPath().resolve("missing.so");

    // Default path
    assertEquals(exists, Settings.file(P, exists, false, "install it").get());
    assertTrue(Settings.file(P, missing, false, "install it").isEmpty());
    assertTrue("a missing default optional file is not a warning", warnings.isEmpty());

    // Explicit path, optional : a warning
    System.setProperty(P, missing.toString());
    assertTrue(Settings.file(P, exists, false, "install it").isEmpty());
    assertEquals(1, warnings.size());
    assertTrue(warnings.get(0), warnings.get(0).contains("-D" + P) && warnings.get(0).contains("install it"));

    // Required : an exception
    try {
      Settings.file(P, exists, true, "install it");
      fail();
    } catch (IllegalStateException e) {
      assertTrue(e.getMessage(), e.getMessage().contains("install it"));
    }
    System.clearProperty(P);
    try {
      Settings.file(P, missing, true, "brew install mesa");
      fail();
    } catch (IllegalStateException e) {
      assertTrue(e.getMessage(), e.getMessage().contains(missing.toString()));
    }
    assertFalse(Files.exists(missing));
  }
}
