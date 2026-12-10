// SPDX-FileCopyrightText : © 2025-2026 TU Wien <vadl@tuwien.ac.at>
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

package vadl.lcb.template.lib.Target.MCTargetDesc;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import vadl.configuration.LcbConfiguration;
import vadl.cppCodeGen.common.PureFunctionCodeGenerator;
import vadl.cppCodeGen.model.CppFunctionCode;
import vadl.lcb.codegen.assembly.AssemblyInstructionPrinterCodeGenerator;
import vadl.lcb.passes.llvmLowering.GenerateTableGenMachineInstructionRecordPass;
import vadl.lcb.passes.llvmLowering.GenerateTableGenPseudoInstructionRecordPass;
import vadl.lcb.passes.llvmLowering.tablegen.model.TableGenInstruction;
import vadl.lcb.passes.llvmLowering.tablegen.model.TableGenMachineInstruction;
import vadl.lcb.passes.llvmLowering.tablegen.model.TableGenPseudoInstruction;
import vadl.lcb.template.CommonVarNames;
import vadl.lcb.template.LcbTemplateRenderingPass;
import vadl.pass.PassResults;
import vadl.template.Renderable;
import vadl.viam.Function;
import vadl.viam.PrintableInstruction;
import vadl.viam.Specification;
import vadl.viam.graph.Graph;
import vadl.viam.graph.dependency.FuncCallNode;

/**
 * This file contains the implementation for emitting asm instructions.
 */
public class EmitInstPrinterCppFilePass extends LcbTemplateRenderingPass {

  public EmitInstPrinterCppFilePass(LcbConfiguration lcbConfiguration)
      throws IOException {
    super(lcbConfiguration);
  }

  @Override
  protected String getTemplatePath() {
    return "lcb/llvm/lib/Target/MCTargetDesc/TargetInstPrinter.cpp";
  }

  @Override
  protected String getOutputPath() {
    var processorName = lcbConfiguration().targetName().value();
    return "llvm/lib/Target/" + processorName + "/MCTargetDesc/"
        + processorName + "InstPrinter.cpp";
  }

  record TemplatePrintableInstruction(String name, CppFunctionCode code) implements Renderable {

    @Override
    public Map<String, Object> renderObj() {
      return Map.of(
          "name", name,
          "code", code
      );
    }
  }

  @Override
  protected Map<String, Object> createVariables(final PassResults passResults,
                                                Specification specification) {
    var instructionsMap = supportedInstruction(passResults);

    return Map.of(CommonVarNames.NAMESPACE,
        lcbConfiguration().targetName().value().toLowerCase(),
        "instructions", genPrintableInstructions(instructionsMap, passResults),
        "calledFunctions", instructionsMap.keySet().stream().flatMap(this::calledFunctions)
            .distinct().map(this::genFunctionDefinition).toList()
    );
  }

  private List<TemplatePrintableInstruction> genPrintableInstructions(
      Map<PrintableInstruction, TableGenInstruction> supported, PassResults passResults) {
    return supported.entrySet().stream().map(
        entry -> {
          var inst = entry.getKey();
          var tableGen = entry.getValue();
          var codeGen = new AssemblyInstructionPrinterCodeGenerator();
          var result = codeGen.generateFunctionBody(passResults, inst, tableGen);
          return new TemplatePrintableInstruction(inst.identifier().simpleName(), result);
        }
    ).toList();
  }

  private String genFunctionDefinition(Function function) {
    return new PureFunctionCodeGenerator(function).genFunctionDefinition();
  }

  private Stream<Function> calledFunctions(PrintableInstruction instruction) {
    return calledFunctions(instruction.assembly().function().behavior());
  }

  private Stream<Function> calledFunctions(Graph behavior) {
    var functions = behavior.getNodes(FuncCallNode.class)
        .map(FuncCallNode::function).distinct().toList();
    // Also collect nested function calls
    // This terminates, since recursion is not allowed in functions
    return functions.stream()
        .flatMap(f -> Stream.concat(calledFunctions(f.behavior()), Stream.of(f)));
  }

  private Map<PrintableInstruction, TableGenInstruction> supportedInstruction(
      PassResults passResults) {
    var machineRecords = (List<TableGenMachineInstruction>) passResults.lastResultOf(
        GenerateTableGenMachineInstructionRecordPass.class);

    var pseudoRecords = (List<TableGenPseudoInstruction>) passResults.lastResultOf(
        GenerateTableGenPseudoInstructionRecordPass.class);

    var supported = new HashMap<PrintableInstruction, TableGenInstruction>();
    machineRecords.forEach(r -> supported.put(r.instruction(), r));
    pseudoRecords.forEach(r -> supported.put(r.pseudoInstruction(), r));
    return supported;
  }
}