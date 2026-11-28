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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import panamagl.opengl.GL;

/**
 * The GLU functions setting the matrices, in Java, for the OpenGL contexts that the GLU library of
 * the OS cannot draw with : <code>glu32.dll</code> calls <code>opengl32.dll</code>, which does not
 * see an EGL context of Mesa on Windows (see {@link GL_windows_egl}).
 *
 * <p>Same results as the GLU of Mesa (SGI) : the matrices are multiplied with the current one by
 * <code>glMultMatrixd</code>, the arrays are in column-major order.
 */
public final class GLU_java {
  public static final int GLU_VERSION = 100800;
  public static final int GLU_EXTENSIONS = 100801;
  public static final int GLU_INVALID_ENUM = 100900;
  public static final int GLU_INVALID_VALUE = 100901;
  public static final int GLU_OUT_OF_MEMORY = 100902;
  public static final int GLU_INVALID_OPERATION = 100904;

  static final Map<Integer, String> ERRORS = Map.ofEntries(
      Map.entry(GL.GL_NO_ERROR, "no error"),
      Map.entry(GL.GL_INVALID_ENUM, "invalid enumerant"),
      Map.entry(GL.GL_INVALID_VALUE, "invalid value"),
      Map.entry(GL.GL_INVALID_OPERATION, "invalid operation"),
      Map.entry(GL.GL_STACK_OVERFLOW, "stack overflow"),
      Map.entry(GL.GL_STACK_UNDERFLOW, "stack underflow"),
      Map.entry(GL.GL_OUT_OF_MEMORY, "out of memory"),
      Map.entry(GL.GL_INVALID_FRAMEBUFFER_OPERATION, "invalid framebuffer operation"),
      Map.entry(GLU_INVALID_ENUM, "invalid enumerant"),
      Map.entry(GLU_INVALID_VALUE, "invalid value"),
      Map.entry(GLU_OUT_OF_MEMORY, "out of memory"),
      Map.entry(GLU_INVALID_OPERATION, "invalid operation"));

  /** The C strings returned, allocated once. */
  private static final Map<String, MemorySegment> STRINGS = new ConcurrentHashMap<>();

  private GLU_java() {}

  /** @return the exception thrown by the GLU functions not implemented in Java. */
  public static UnsupportedOperationException unsupported(String function) {
    return new UnsupportedOperationException(function + " is not available with EGL on Windows : "
        + "glu32.dll draws with opengl32.dll, which does not see the EGL context. The GLU "
        + "functions available are implemented in Java : the matrices (gluPerspective, gluLookAt, "
        + "gluOrtho2D, gluPickMatrix, gluProject, gluUnProject) and the quadrics (gluSphere, "
        + "gluCylinder, gluDisk, gluPartialDisk)");
  }

  public static void gluPerspective(GL gl, double fovy, double aspect, double zNear, double zFar) {
    double radians = fovy / 2 * Math.PI / 180;
    double deltaZ = zFar - zNear;
    double sine = Math.sin(radians);
    if (deltaZ == 0 || sine == 0 || aspect == 0)
      return;
    double cotangent = Math.cos(radians) / sine;

    double[] m = identity();
    m[0] = cotangent / aspect;
    m[5] = cotangent;
    m[10] = -(zFar + zNear) / deltaZ;
    m[11] = -1;
    m[14] = -2 * zNear * zFar / deltaZ;
    m[15] = 0;
    multMatrix(gl, m);
  }

  public static void gluLookAt(GL gl, double eyeX, double eyeY, double eyeZ, double centerX,
      double centerY, double centerZ, double upX, double upY, double upZ) {
    double[] forward = normalize(new double[] {centerX - eyeX, centerY - eyeY, centerZ - eyeZ});
    double[] side = normalize(cross(forward, new double[] {upX, upY, upZ}));
    double[] up = cross(side, forward);

    double[] m = identity();
    for (int i = 0; i < 3; i++) {
      m[i * 4] = side[i];
      m[i * 4 + 1] = up[i];
      m[i * 4 + 2] = -forward[i];
    }
    multMatrix(gl, m);
    gl.glTranslated(-eyeX, -eyeY, -eyeZ);
  }

  public static void gluOrtho2D(GL gl, double left, double right, double bottom, double top) {
    gl.glOrtho(left, right, bottom, top, -1, 1);
  }

  public static void gluPickMatrix(GL gl, double x, double y, double deltaX, double deltaY,
      MemorySegment viewport) {
    if (deltaX <= 0 || deltaY <= 0)
      return;
    int[] v = viewport.reinterpret(4 * JAVA_INT.byteSize()).toArray(JAVA_INT);
    gl.glTranslatef((float) ((v[2] - 2 * (x - v[0])) / deltaX),
        (float) ((v[3] - 2 * (y - v[1])) / deltaY), 0);
    gl.glScalef((float) (v[2] / deltaX), (float) (v[3] / deltaY), 1);
  }

  /** @return GL_TRUE (1), or GL_FALSE (0) if the point projects to infinity. */
  public static int gluProject(GL gl, double objX, double objY, double objZ, MemorySegment model,
      MemorySegment projection, MemorySegment viewport, MemorySegment winX, MemorySegment winY,
      MemorySegment winZ) {
    double[] in = multiply(matrix(model), new double[] {objX, objY, objZ, 1});
    double[] out = multiply(matrix(projection), in);
    if (out[3] == 0)
      return GL.GL_FALSE;
    int[] v = viewport.reinterpret(4 * JAVA_INT.byteSize()).toArray(JAVA_INT);
    for (int i = 0; i < 3; i++)
      out[i] = out[i] / out[3] * 0.5 + 0.5;
    set(winX, out[0] * v[2] + v[0]);
    set(winY, out[1] * v[3] + v[1]);
    set(winZ, out[2]);
    return GL.GL_TRUE;
  }

  /** @return GL_TRUE (1), or GL_FALSE (0) if the matrices cannot be inverted. */
  public static int gluUnProject(GL gl, double winX, double winY, double winZ, MemorySegment model,
      MemorySegment projection, MemorySegment viewport, MemorySegment objX, MemorySegment objY,
      MemorySegment objZ) {
    double[] inverse = invert(multiplyMatrices(matrix(model), matrix(projection)));
    if (inverse == null)
      return GL.GL_FALSE;
    int[] v = viewport.reinterpret(4 * JAVA_INT.byteSize()).toArray(JAVA_INT);
    double[] in = {(winX - v[0]) / v[2] * 2 - 1, (winY - v[1]) / v[3] * 2 - 1, winZ * 2 - 1, 1};
    double[] out = multiply(inverse, in);
    if (out[3] == 0)
      return GL.GL_FALSE;
    set(objX, out[0] / out[3]);
    set(objY, out[1] / out[3]);
    set(objZ, out[2] / out[3]);
    return GL.GL_TRUE;
  }

  /** @return the description of a GL or GLU error, NULL for an unknown one. */
  public static MemorySegment gluErrorString(GL gl, int error) {
    String message = ERRORS.get(error);
    return message == null ? MemorySegment.NULL : string(message);
  }

  /** @return the GLU version (1.3) or extensions (none), NULL for another name. */
  public static MemorySegment gluGetString(GL gl, int name) {
    return name == GLU_VERSION ? string("1.3")
        : name == GLU_EXTENSIONS ? string("") : MemorySegment.NULL;
  }

  // Matrices in column-major order, as OpenGL : m[column * 4 + row]

  static double[] identity() {
    double[] m = new double[16];
    m[0] = m[5] = m[10] = m[15] = 1;
    return m;
  }

  /** @return m * v */
  static double[] multiply(double[] m, double[] v) {
    double[] out = new double[4];
    for (int i = 0; i < 4; i++)
      out[i] = v[0] * m[i] + v[1] * m[4 + i] + v[2] * m[8 + i] + v[3] * m[12 + i];
    return out;
  }

  /** @return the product applying a then b, as __gluMultMatricesd of Mesa : b * a. */
  static double[] multiplyMatrices(double[] a, double[] b) {
    double[] r = new double[16];
    for (int i = 0; i < 4; i++)
      for (int j = 0; j < 4; j++)
        r[i * 4 + j] = a[i * 4] * b[j] + a[i * 4 + 1] * b[4 + j] + a[i * 4 + 2] * b[8 + j]
            + a[i * 4 + 3] * b[12 + j];
    return r;
  }

  /** @return the inverse of m, null if m cannot be inverted. */
  static double[] invert(double[] m) {
    double[] inv = new double[16];
    inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15]
        + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10];
    inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15]
        - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10];
    inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15]
        + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9];
    inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14]
        - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9];
    inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15]
        - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10];
    inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15]
        + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10];
    inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15]
        - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9];
    inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14]
        + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9];
    inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15]
        + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6];
    inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15]
        - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6];
    inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15]
        + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5];
    inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14]
        - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5];
    inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11]
        - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6];
    inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11]
        + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6];
    inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11]
        - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5];
    inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10]
        + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5];

    double det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12];
    if (det == 0)
      return null;
    for (int i = 0; i < 16; i++)
      inv[i] /= det;
    return inv;
  }

  static double[] cross(double[] a, double[] b) {
    return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0]};
  }

  static double[] normalize(double[] v) {
    double length = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    if (length != 0)
      for (int i = 0; i < 3; i++)
        v[i] /= length;
    return v;
  }

  static double[] matrix(MemorySegment m) {
    return m.reinterpret(16 * JAVA_DOUBLE.byteSize()).toArray(JAVA_DOUBLE);
  }

  static void multMatrix(GL gl, double[] m) {
    try (Arena arena = Arena.ofConfined()) {
      gl.glMultMatrixd(arena.allocateFrom(JAVA_DOUBLE, m));
    }
  }

  static void set(MemorySegment pointer, double value) {
    pointer.reinterpret(JAVA_DOUBLE.byteSize()).set(JAVA_DOUBLE, 0, value);
  }

  static MemorySegment string(String s) {
    return STRINGS.computeIfAbsent(s, k -> Arena.global().allocateFrom(k));
  }
}
