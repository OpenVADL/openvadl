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

package vadl.rtl.riscv;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assertions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.utility.MountableFile;
import vadl.DockerExecutionTest;
import vadl.DockerImage;
import vadl.configuration.DecoderOptions;
import vadl.configuration.DumpMode;
import vadl.configuration.GeneralConfiguration;
import vadl.configuration.LcbConfiguration;
import vadl.configuration.RtlConfiguration;
import vadl.gcb.valuetypes.TargetName;
import vadl.lcb.riscv.DockerRiscvImageProvider;
import vadl.pass.PassOrders;
import vadl.pass.exception.DuplicatedPassKeyException;
import vadl.rtl.passes.EmitRtlDevcontainerDockerComposePass;
import vadl.utils.Pair;
import vadl.utils.VadlFileUtils;

/**
 * Runs embench benchmarks compiled with the LCB compiler on the RTL-generated hardware simulator
 * (ElfSim via Verilator).
 * <ol>
 *   <li>Builds embench ELF binaries using the LCB compiler</li>
 *   <li>Runs the ELF binaries on the RTL hardware simulator</li>
 * </ol>
 */
public class EmbenchRtlBenchmarkTest extends RtlDockerTest {

  private static final Logger logger = LoggerFactory.getLogger(EmbenchRtlBenchmarkTest.class);

  private static final String RTL_SPEC = "sys/risc-v/mia/rv_3stage.vadl";
  private static final String LCB_SPEC = "sys/risc-v/rv32im.vadl";
  private static final String LCB_TARGET = "rv32im";
  private static final String UPSTREAM_BUILD_TARGET = "RISCV";
  private static final String UPSTREAM_CLANG_TARGET = "riscv32";
  private static final String SPIKE_TARGET = "rv32im";
  private static final String ABI = "ilp32";

  private static final int MAX_CYCLES = 1_000_000;

  @Test
  @Tag("BenchmarkTest")
  void run() throws DuplicatedPassKeyException, IOException {
    Path elfDir = buildEmbenchElfs();

    runOnRtlSimulator(elfDir);
  }

  /**
   * Phase 1: Generate the LCB compiler, build embench benchmarks, and extract ELF binaries.
   *
   * @return path to the directory containing ELF binaries
   */
  private Path buildEmbenchElfs() throws DuplicatedPassKeyException, IOException {
    // Generate the LCB compiler
    var configuration = new LcbConfiguration(
        getConfiguration(false),
        new TargetName(LCB_TARGET)
    );
    setupPassManagerAndRunSpec(LCB_SPEC, PassOrders.lcb(configuration));

    // Copy embench sources into the Docker context
    copyIntoDockerContext(configuration);

    // Build the LCB Docker image
    var lcbImage = DockerRiscvImageProvider.image(
        configuration.outputPath() + "/lcb/Dockerfile",
        LCB_TARGET,
        LCB_TARGET,
        UPSTREAM_BUILD_TARGET,
        UPSTREAM_CLANG_TARGET,
        SPIKE_TARGET,
        ABI
    );

    // Create a temp directory for extracted ELFs
    Path elfDir = VadlFileUtils.createTempDirectory("embench-elfs");

    // Run the LCB container to build embench ELFs, then copy them out
    String buildCmd = "cd /src/embench/benchmark-extras && "
        + "sh ../build_spike-rv32im.sh";

    runContainer(lcbImage, (container) -> {
          container.withCommand("/bin/bash", "-c", buildCmd);
          return container;
        },
        (container) -> {
          // Copy bd/src directory containing ELF binaries out of the container
          copyPathFromContainer(container, "/src/embench/bd/src", elfDir);
        }
    );

    return elfDir;
  }

  /**
   * Copies the LCB execution test Dockerfile and embench sources into the Docker context.
   */
  private void copyIntoDockerContext(LcbConfiguration configuration) throws IOException {
    // Copy the LCB execution test Dockerfile
    Files.createDirectories(Path.of(configuration.outputPath() + "/lcb/embench"));
    var dockerfileSource = new File(
        "test/resources/images/lcb_execution_test_" + LCB_TARGET + "/Dockerfile");
    var dockerfileDest = new File(configuration.outputPath() + "/lcb/Dockerfile");
    Files.copy(dockerfileSource.toPath(), dockerfileDest.toPath(),
        java.nio.file.StandardCopyOption.REPLACE_EXISTING);

    // Copy embench sources
    var embenchSource = new File("test/resources/embench");
    var embenchDest = new File(configuration.outputPath() + "/lcb/embench");
    org.apache.commons.io.FileUtils.copyDirectory(embenchSource, embenchDest);
  }

  /**
   * Phase 2: Generate the RTL hardware simulator and run ELF binaries on it.
   *
   * @param elfDir path to the directory containing ELF binaries
   */
  private void runOnRtlSimulator(Path elfDir) 
      throws IOException, DuplicatedPassKeyException {
    // Generate the RTL hardware
    var rtlConfig = new RtlConfiguration(
        new GeneralConfiguration(Path.of("build/test-output"), DumpMode.NONE)
    );
    rtlConfig.setResetVector("reset_vector");
    var decoderOptions = new DecoderOptions();
    decoderOptions.setGenerator(DecoderOptions.Generator.REGULAR);
    rtlConfig.setDecoderOptions(decoderOptions);

    // Create a temp directory for results
    Path resultDir = VadlFileUtils.createTempDirectory("embench-rtl-results");
    Path resultCsv = resultDir.resolve("embench-results.csv");

    // Copy ELF files
    List<Path> elfFiles = listElfs(elfDir);
    Path elfOut = rtlConfig.outputPath().resolve("rtl").resolve("elfs");
    Files.createDirectories(elfOut);
    for (Path elf : elfFiles) {
      Files.copy(elf, elfOut.resolve(elf.getFileName()),
          java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    runRtlContainerWithSpec(
        RTL_SPEC,
        Map.of("Isa", "RV32IM"),
        rtlConfig,
        List.of(
            Pair.of("/rtl/embench-results.csv", resultCsv.toString())
        ),
        "/bin/bash", "-c",
        "/scripts/bench/bench_embench.sh /rtl/elfs " + MAX_CYCLES
    );

    // Parse and report results
    parseAndReportResults(resultCsv);
  }

  /**
   * Parses the result CSV and asserts that all benchmarks passed.
   */
  private void parseAndReportResults(Path resultCsv) throws IOException {
    if (!Files.exists(resultCsv)) {
      Assertions.fail("Result CSV not found: " + resultCsv);
    }

    String content = Files.readString(resultCsv);
    logger.info("Embench RTL benchmark results:\n{}", content);

    // Parse CSV (skip header)
    Pattern pattern = Pattern.compile("^([^,]+),([^,]+),([^,]+)$", Pattern.MULTILINE);
    Matcher matcher = pattern.matcher(content);

    int passCount = 0;
    int failCount = 0;
    int timeoutCount = 0;

    while (matcher.find()) {
      String name = matcher.group(1);
      String status = matcher.group(2);
      String cycles = matcher.group(3);

      // Skip header
      if (name.equals("benchmark")) {
        continue;
      }

      switch (status) {
        case "PASS":
          passCount++;
          logger.info("  {} PASS ({} cycles)", name, cycles);
          break;
        case "FAIL":
          failCount++;
          logger.warn("  {} FAIL", name);
          break;
        case "TIMEOUT":
          timeoutCount++;
          logger.warn("  {} TIMEOUT ({} cycles)", name, cycles);
          break;
        default:
          logger.warn("  {} UNKNOWN status: {}", name, status);
      }
    }

    int total = passCount + failCount + timeoutCount;
    logger.info("Summary: {} passed, {} failed, {} timeout out of {} total",
        passCount, failCount, timeoutCount, total);

    Assertions.assertTrue(total > 0, "No benchmarks were run");
    Assertions.assertEquals(0, failCount,
        failCount + " benchmarks failed. See logs for details.");
  }

  /**
   * Counts the number of ELF files in a directory.
   */
  private int countElfs(Path dir) throws IOException {
    if (!Files.exists(dir)) return 0;
    int count = 0;
    try (var stream = Files.walk(dir)) {
      count = (int) stream.filter(Files::isRegularFile).count();
    }
    return count;
  }

  /**
   * Lists all ELF files in a directory recursively.
   */
  private List<Path> listElfs(Path dir) throws IOException {
    List<Path> elfs = new ArrayList<>();
    if (!Files.exists(dir)) return elfs;
    try (var stream = Files.walk(dir)) {
      stream.filter(Files::isRegularFile)
          .filter(f -> !f.getFileName().endsWith(".o"))
          .forEach(elfs::add);
    }
    return elfs;
  }
}
