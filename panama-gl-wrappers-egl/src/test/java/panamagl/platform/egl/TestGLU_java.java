/*******************************************************************************
 * Copyright (c) 2022, 2023 Martin Pernollet & contributors.
 *
 * This library is free software; you can redistribute it and/or modify it under the terms of the
 * GNU Lesser General Public License as published by the Free Software Foundation; either version
 * 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
 * even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License along with this library;
 * if not, write to the Free Software Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA
 * 02110-1301, USA
 *******************************************************************************/
package panamagl.platform.egl;

import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.junit.Assert;
import org.junit.Test;
import panamagl.opengl.GL;

/** {@link GLU_java} without OpenGL : the matrix algebra, project / unproject, strings. */
public class TestGLU_java {
  @Test
  public void invert() {
    double[] m = {2, 0, 0, 0, 0, 4, 0, 0, 0, 0, 8, 0, 1, 2, 3, 1};
    double[] product = GLU_java.multiplyMatrices(m, GLU_java.invert(m));
    Assert.assertArrayEquals(GLU_java.identity(), product, 1e-12);

    Assert.assertNull(GLU_java.invert(new double[16]));
  }

  @Test
  public void unprojectInvertsProject() {
    try (Arena arena = Arena.ofConfined()) {
      // A perspective projection and a translated model
      double f = 1 / Math.tan(Math.toRadians(30));
      double[] p = {f / 1.5, 0, 0, 0, 0, f, 0, 0, 0, 0, -51 / 49., -1, 0, 0, -100 / 49., 0};
      double[] m = GLU_java.identity();
      m[12] = 0.5;
      m[14] = -5;
      MemorySegment model = arena.allocateFrom(JAVA_DOUBLE, m);
      MemorySegment projection = arena.allocateFrom(JAVA_DOUBLE, p);
      MemorySegment viewport = arena.allocateFrom(JAVA_INT, 0, 0, 300, 200);
      MemorySegment win = arena.allocate(JAVA_DOUBLE, 3);
      MemorySegment obj = arena.allocate(JAVA_DOUBLE, 3);

      Assert.assertEquals(GL.GL_TRUE, GLU_java.gluProject(null, 0.25, -0.5, 1, model, projection,
          viewport, win, win.asSlice(8), win.asSlice(16)));
      double[] w = win.toArray(JAVA_DOUBLE);
      Assert.assertTrue(w[0] > 0 && w[0] < 300 && w[1] > 0 && w[1] < 200 && w[2] > 0 && w[2] < 1);

      Assert.assertEquals(GL.GL_TRUE, GLU_java.gluUnProject(null, w[0], w[1], w[2], model,
          projection, viewport, obj, obj.asSlice(8), obj.asSlice(16)));
      Assert.assertArrayEquals(new double[] {0.25, -0.5, 1}, obj.toArray(JAVA_DOUBLE), 1e-9);

      // A point on the eye plane projects to infinity
      Assert.assertEquals(GL.GL_FALSE, GLU_java.gluProject(null, 0, 0, 5, model, projection,
          viewport, win, win.asSlice(8), win.asSlice(16)));
    }
  }

  @Test
  public void strings() {
    Assert.assertEquals("invalid enumerant", GLU_java.gluErrorString(null, GL.GL_INVALID_ENUM).getString(0));
    Assert.assertEquals("no error", GLU_java.gluErrorString(null, GL.GL_NO_ERROR).getString(0));
    Assert.assertEquals(0, GLU_java.gluErrorString(null, 12345).address());
    Assert.assertEquals("1.3", GLU_java.gluGetString(null, GLU_java.GLU_VERSION).getString(0));
    Assert.assertEquals("", GLU_java.gluGetString(null, GLU_java.GLU_EXTENSIONS).getString(0));
    Assert.assertEquals(0, GLU_java.gluGetString(null, 0).address());
  }
}
