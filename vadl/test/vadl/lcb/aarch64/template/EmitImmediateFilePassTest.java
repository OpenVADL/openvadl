// SPDX-FileCopyrightText : © 2026 TU Wien <vadl@tuwien.ac.at>
// SPDX-License-Identifier: GPL-3.0-or-later
//
// This program is free software: you can redistribute it and/or modify
// it under the terms of the GNU General Public License as published by
// the Free Software Foundation, either version 3 of the License, or
// (at your option) any later version.
//
// This program is distributed in the hope that it will be useful,
// but WITHOUT ANY WARRANTY; without even the implied warranty of
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
// GNU General Public License for more details.
//
// You should have received a copy of the GNU General Public License
// along with this program.  If not, see <https://www.gnu.org/licenses/>.

package vadl.lcb.aarch64.template;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vadl.lcb.AbstractLcbTest;
import vadl.lcb.template.lib.Target.Utils.EmitImmediateFilePass;
import vadl.pass.PassKey;
import vadl.pass.exception.DuplicatedPassKeyException;
import vadl.template.AbstractTemplateRenderingPass;

public class EmitImmediateFilePassTest extends AbstractLcbTest {

  private Path generatedFile;

  @BeforeEach
  void generate() throws IOException, DuplicatedPassKeyException {
    var testSetup = runLcb(getConfiguration(false), "sys/aarch64/aarch64-abi.vadl",
        new PassKey(EmitImmediateFilePass.class.getName()));
    generatedFile = ((AbstractTemplateRenderingPass.Result) testSetup.passManager()
        .getPassResults().lastResultOf(EmitImmediateFilePass.class)).emittedFile();
  }

  /**
   * The immediate of {@code ADDXI} is {@code imm12 as BitsX}.
   */
  @Test
  void zeroExtendedImmediateIsUnsigned() throws IOException {
    assertPredicate("AArch64Base_AddSubImmFormat_imm12X_predicate", "(VADL_and("
        + "VADL_ugeq(imm12X, 64, ((uint64_t) 0x0 ), 64), 1, "
        + "VADL_uleq(imm12X, 64, ((uint64_t) 0xfff ), 64), 1)");
  }

  /**
   * The immediate of {@code ADDXI12} is {@code imm12 as BitsX << 12}.
   */
  @Test
  void allShiftedOutBitsMustBeZero() throws IOException {
    assertPredicate("AArch64Base_AddSubImmFormat_imm12S_predicate", "(VADL_and("
        + "VADL_equ(VADL_and(imm12S, 64, ((int64_t) 0xfff ), 64), 64, ((uint64_t) 0x0 ), 64), 1, "
        + "VADL_and(VADL_ugeq(imm12S, 64, ((uint64_t) 0x0 ), 64), 1, "
        + "VADL_uleq(imm12S, 64, ((uint64_t) 0xffffff ), 64), 1), 1)");
  }

  private void assertPredicate(String name, String condition) throws IOException {
    var lines = Files.readAllLines(generatedFile);
    var parameter = name.split("_")[2];
    var header = lines.indexOf("static bool %s(uint64_t %s) {".formatted(name, parameter));
    assertEquals("return %s ? ((bool) 0x1 ): ((bool) 0x0 ));".formatted(condition),
        lines.get(header + 1).trim());
  }
}
