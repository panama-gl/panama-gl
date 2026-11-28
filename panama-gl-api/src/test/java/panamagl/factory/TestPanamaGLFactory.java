package panamagl.factory;

import org.junit.Assert;
import org.junit.Test;
import panamagl.platform.Platform;

public class TestPanamaGLFactory {
  @Test
  public void givenNoWrapper_whenSelectingFactory_thenSuggestTheWrapperOfTheOS() {
    Platform linux = new Platform("Linux", "6.8", "amd64", "25", false, false, true, false);

    try {
      PanamaGLFactory.selectDefaultFor(linux);
      Assert.fail("No wrapper is on the classpath of panama-gl-api");
    } catch (IllegalStateException e) {
      Assert.assertTrue(e.getMessage(), e.getMessage().contains("panama-gl-wrappers-linux"));
      Assert.assertTrue(e.getMessage(), e.getMessage().contains("panama-gl-wrappers-all"));
    }
  }

  @Test
  public void givenNoWrapper_whenRequestingAFactoryByName_thenSayWhichAreAvailable() {
    Platform linux = new Platform("Linux", "6.8", "amd64", "25", false, false, true, false);
    String previous = System.getProperty(PanamaGLFactory.FACTORY_PROPERTY);
    System.setProperty(PanamaGLFactory.FACTORY_PROPERTY, "egl");
    try {
      PanamaGLFactory.selectFor(linux);
      Assert.fail("No wrapper is on the classpath of panama-gl-api");
    } catch (IllegalStateException e) {
      Assert.assertTrue(e.getMessage(), e.getMessage().contains("Unknown factory 'egl'"));
      Assert.assertTrue(e.getMessage(), e.getMessage().contains("-D" + PanamaGLFactory.FACTORY_PROPERTY));
      Assert.assertTrue(e.getMessage(), e.getMessage().contains("panama-gl-wrappers-egl"));
    } finally {
      if (previous == null)
        System.clearProperty(PanamaGLFactory.FACTORY_PROPERTY);
      else
        System.setProperty(PanamaGLFactory.FACTORY_PROPERTY, previous);
    }
  }

  @Test
  public void wrapperArtifact() {
    Assert.assertEquals("panama-gl-wrappers-windows", PanamaGLFactory.wrapperArtifact(
        new Platform("Windows 11", "10.0", "aarch64", "25", true, false, false, false)));
    Assert.assertEquals("panama-gl-wrappers-macos", PanamaGLFactory.wrapperArtifact(
        new Platform("Mac OS X", "15.0", "aarch64", "25", false, true, true, false)));
    Assert.assertEquals("panama-gl-wrappers-linux", PanamaGLFactory.wrapperArtifact(
        new Platform("Linux", "6.8", "amd64", "25", false, false, true, false)));
  }
}
