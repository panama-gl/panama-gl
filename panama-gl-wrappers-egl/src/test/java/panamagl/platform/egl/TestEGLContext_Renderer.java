package panamagl.platform.egl;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.util.Optional;
import org.junit.Test;

/** The warning when Mesa falls back to another driver than the one requested : pure Java. */
public class TestEGLContext_Renderer {
  static Optional<String> warning(String requested, String renderer, boolean software, String icd) {
    return EGLContext.rendererWarning(requested, "GALLIUM_DRIVER=" + requested, renderer, software, icd);
  }

  @Test
  public void noWarningWhenTheRequestedDriverRenders() {
    assertFalse(warning(null, "llvmpipe (LLVM 21)", false, null).isPresent());
    assertFalse(warning("zink", "zink Vulkan 1.4(llvmpipe (LLVM 21.1.8, 256 bits))", true, null).isPresent());
    assertFalse(warning("llvmpipe", "llvmpipe (LLVM 21)", false, null).isPresent());
    assertFalse(warning("d3d12", "D3D12 (Microsoft Basic Render Driver)", false, null).isPresent());
    // A hardware driver cannot be checked by name
    assertFalse(warning("radeonsi", "AMD Radeon RX 7600", false, null).isPresent());
  }

  @Test
  public void zinkFellBackToLlvmpipe() {
    String w = warning("zink", "llvmpipe (LLVM 21)", false, null).get();
    assertTrue(w, w.contains("GALLIUM_DRIVER=zink requested"));
    assertTrue(w, w.contains("'llvmpipe (LLVM 21)'"));
    assertTrue(w, w.contains("LIBGL_ALWAYS_SOFTWARE=1"));
    assertTrue(w, w.contains("Vulkan driver is installed"));

    // With LIBGL_ALWAYS_SOFTWARE and a Vulkan driver file that does not exist
    w = warning("zink", "llvmpipe (LLVM 21)", true, "/missing/lvp_icd.json").get();
    assertFalse(w, w.contains("LIBGL_ALWAYS_SOFTWARE=1 to"));
    assertTrue(w, w.contains("/missing/lvp_icd.json does not exist"));
    assertTrue(w, w.contains("elevated processes"));
  }

  @Test
  public void hintsWhenZinkCannotStart() {
    // eglInitialize fails when Zink finds no Vulkan device : the error tells why
    String hints = EGLContext.driverHints("zink", false, null);
    assertTrue(hints, hints.contains("LIBGL_ALWAYS_SOFTWARE=1"));
    assertTrue(hints, hints.contains("vulkaninfo"));
    assertTrue(EGLContext.driverHints("llvmpipe", false, null).isEmpty());
    assertTrue(EGLContext.driverHints(null, false, null).isEmpty());
  }

  @Test
  public void otherFallbacks() {
    assertTrue(warning("d3d12", "llvmpipe (LLVM 21)", false, null).isPresent());
    assertTrue(warning("llvmpipe", "softpipe", false, null).isPresent());
  }
}
