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

package vadl.lcb.passes.llvmLowering;

import static java.util.Objects.requireNonNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import vadl.configuration.GeneralConfiguration;
import vadl.pass.Pass;
import vadl.pass.PassName;
import vadl.pass.PassResults;
import vadl.types.BuiltInTable;
import vadl.utils.Pair;
import vadl.viam.Definition;
import vadl.viam.Instruction;
import vadl.viam.Logic;
import vadl.viam.MicroArchitecture;
import vadl.viam.Specification;
import vadl.viam.Stage;
import vadl.viam.graph.dependency.MiaBuiltInCall;

/**
 * Gathers all the necessary data to generate an LLVM Machine Scheduling Model
 * from the MiA and ISA. As part of this process deduplication of equivalent
 * read and write resources is performed.
 */
public class LlvmSchedLoweringPass extends Pass {

  public LlvmSchedLoweringPass(GeneralConfiguration configuration) {
    super(configuration);
  }

  @Override
  public PassName getName() {
    return new PassName("llvmSchedLowering");
  }

  @Nullable
  @Override
  public Object execute(PassResults passResults, Specification viam) throws IOException {

    final var optMia = viam.mia();

    if (optMia.isEmpty()) {
      return null;
    }

    final var mia = optMia.get();

    final var model = createMiaModel(mia);

    throw new RuntimeException("TODO: Implement LlvmSchedLoweringPass.execute");
  }

  private static MiaModel createMiaModel(MicroArchitecture mia) {
    final var byDestination = mia.instructionFlowsByDestination();

    final var pipelinesByEnd = new HashMap<Definition, PipelinePart>();

    final var leafPipelines = new ArrayList<FullPipeline>(
        mia.instructionFlowLeaves().size()
    );

    for (var leaf : mia.instructionFlowLeaves()) {
      final var toLeaf = byDestination.get(leaf);

      final var instructionsAtLeaf = toLeaf == null
          ? new HashSet<>(mia.isa().ownInstructions())
          : toLeaf.allowedInstructions();

      final var leafPart = createPipelineParts(mia, pipelinesByEnd, leaf, instructionsAtLeaf);

      final var fullPipeline = createFullPipelineFromParts(leafPart, instructionsAtLeaf);

      leafPipelines.add(fullPipeline);
    }

    return new MiaModel(leafPipelines);
  }

  /**
   * Creates a pipeline ending at {@code end} and starting at the earliest
   * predecessor at which all reaching instructions are postdominated by
   * {@code end}.
   *
   * <p>The generated pipelines fulfill a few important invariants:
   * <ul>
   *   <li>Every {@link Definition} in the stage tree is part of exactly one
   *       pipeline.
   *   <li>There is no non-leaf pipeline that has exactly one successor
   *       pipeline. <br>
   *       This follows from each pipeline containing exactly those
   *       predecessors of {@code end} for which all reaching instructions are
   *       postdominated by {@code end}. It does <em>not</em> hold for leaf
   *       pipelines since there may be instructions that "early-out", i.e.
   *       cases where some instructions retire while others proceed to a
   *       unique next element.
   * </ul>
   *
   * @param mia            The {@link MicroArchitecture} under consideration.
   * @param pipelinesByEnd A mapping from definitions to pipelines that end at
   *                       them.
   * @param end            The last definition in the pipeline being built.
   * @param instrsAtEnd    All the instructions that may reach {@code end}.
   * @return               The unique {@link PipelinePart} ending at the given
   *                       {@code end} definition.
   */
  private static PipelinePart createPipelineParts(
      MicroArchitecture mia,
      HashMap<Definition, PipelinePart> pipelinesByEnd,
      Definition end,
      Set<Instruction> instrsAtEnd
  ) {
    final var existing = pipelinesByEnd.get(end);

    // If there is already a pipeline for the given `end`, return it. This
    // makes sure that there are no duplicate pipelines.
    if (existing != null) {
      return existing;
    }

    final var byDestination = mia.instructionFlowsByDestination();
    final var bySource = mia.instructionFlowsBySource();

    final var elements = new ArrayList<Definition>();

    var curr = end;

    while (true) {
      elements.add(curr);

      final var toCurr = byDestination.get(curr);

      // If there is no flow to the current element, we have reached the root
      // of the stage tree. Create this pipeline with its `prev` field set to
      // `null`.
      if (toCurr == null) {
        Collections.reverse(elements);

        final var pipeline = new PipelinePart(elements, null);
        pipelinesByEnd.put(end, pipeline);

        return pipeline;
      }

      final var prev = toCurr.source();

      final var prevInstrs = toCurr.allowedInstructions();

      final var fromPrev = requireNonNull(bySource.get(prev));

      // If the previous element has more than one successor, we have to
      // consider it as the end of its own pipeline.
      // Otherwise, if the previous element has a different number of
      // instructions from the current one, there are some instructions that
      // end there instead of proceeding to the current element, meaning that
      // the previous element is itself a leaf. Thus, we also consider it as
      // the end of its own pipeline.
      if (fromPrev.size() != 1 || instrsAtEnd.size() != prevInstrs.size()) {
        final var predecessor = createPipelineParts(mia, pipelinesByEnd, prev, prevInstrs);
        Collections.reverse(elements);

        final var pipeline = new PipelinePart(elements, predecessor);
        pipelinesByEnd.put(end, pipeline);

        return pipeline;
      }

      curr = prev;
    }
  }

  private static FullPipeline createFullPipelineFromParts(
      PipelinePart leafPart,
      Set<Instruction> instrsAtEnd
  ) {
    final var builder = new FullPipelineBuilder(leafPart, instrsAtEnd);

    for (var part = leafPart; part != null; part = part.predecessor()) {
      for (int i = part.elements().size() - 1; i >= 0; --i) {
        final var elem = part.elements().get(i);

        switch (elem) {
          case Stage stage -> builder.handleStage(stage, part, i);
          case Logic.ReservationStation rs -> builder.handleReservationStation(rs, part, i);
          default -> throw new IllegalStateException(
              "Unexpected element `%s` of type `%s` in instruction flow graph."
                  .formatted(elem.simpleName(), elem.getClass().getSimpleName())
          );
        }
      }
    }

    return builder.build();
  }

  private record MiaModel(
      List<FullPipeline> pipelines
  ) {}

  private record PipelinePart(
      List<Definition> elements,
      @Nullable PipelinePart predecessor
  ) {}

  private record PipelineElem<T extends Definition>(
      PipelinePart part,
      T elem,
      int index
  ) {}

  private record FullPipeline(
      PipelinePart end,
      PipelineElem<Stage> fetch,
      PipelineElem<Stage> decode,
      @Nullable PipelineElem<Logic.ReservationStation> reservationStation,
      PipelineElem<Stage> compute,
      PipelineElem<Stage> verify,
      Map<Definition, PipelineElem<Stage>> reads,
      Map<Definition, PipelineElem<Stage>> writes,
      Set<Instruction> instrsAtEnd
  ) {}

  private static final class FullPipelineBuilder {

    private final PipelinePart end;
    private @Nullable PipelineElem<Stage> fetch = null;
    private @Nullable PipelineElem<Stage> decode = null;
    private @Nullable PipelineElem<Logic.ReservationStation> reservationStation = null;
    private @Nullable PipelineElem<Stage> compute = null;
    private @Nullable PipelineElem<Stage> verify = null;
    private final Map<Definition, PipelineElem<Stage>> reads = new HashMap<>();
    private final Map<Definition, PipelineElem<Stage>> writes = new HashMap<>();
    private final Set<Instruction> instrsAtEnd;
    private @Nullable PipelineElem<Stage> implicitCallDst = null;

    private static final Map<BuiltInTable.BuiltIn, Integer> relevantBuiltins = Map.of(
        BuiltInTable.FETCH_NEXT, -2,
        BuiltInTable.DECODE, -1,
        BuiltInTable.INSTRUCTION_ADDRESS, 0,
        BuiltInTable.INSTRUCTION_READ, 1,
        BuiltInTable.INSTRUCTION_READ_OR_FORWARD, 1,
        BuiltInTable.INSTRUCTION_COMPUTE, 2,
        BuiltInTable.INSTRUCTION_VERIFY, 3,
        BuiltInTable.INSTRUCTION_WRITE, 4,
        BuiltInTable.INSTRUCTION_RESULTS, 4
    );

    public FullPipelineBuilder(
        PipelinePart end,
        Set<Instruction> instrsAtEnd
    ) {
      this.end = end;
      this.instrsAtEnd = instrsAtEnd;
    }

    public FullPipeline build() {
      if (fetch == null) {
        throw new IllegalStateException("Missing `fetchNext` call.");
      } else if (decode == null) {
        throw new IllegalStateException("Missing `decode` call.");
      }

      return new FullPipeline(
          end,
          requireNonNull(fetch),
          requireNonNull(decode),
          requireNonNull(reservationStation),
          requireNonNull(compute),
          requireNonNull(verify),
          reads,
          writes,
          instrsAtEnd
      );
    }

    public void handleStage(
        Stage stage,
        PipelinePart currPart,
        int index
    ) {
      final var builtinCalls = stage
          .behavior()
          .getNodes(MiaBuiltInCall.class)
          .map(call -> Pair.of(call, relevantBuiltins.get(call.builtIn())))
          .filter(pair -> pair.right() != null)
          .sorted((a, b) -> b.right() - a.right()) // Reverse order.
          .toList();

      final var elem = new PipelineElem<>(currPart, stage, index);

      for (var call : builtinCalls) {
        handleStageBuiltinCall(elem, call.left(), call.right());
      }

      if (!builtinCalls.isEmpty()) {
        implicitCallDst = elem;
      }
    }

    public void handleReservationStation(
        Logic.ReservationStation rs,
        PipelinePart currPart,
        int index
    ) {
      if (this.reservationStation != null) {
        throw new IllegalStateException("Multiple `logic [reservation station]`s.");
      } else if (this.fetch != null || this.decode != null) {
        throw new IllegalStateException("logic [reservation station] before fetchNext or decode.");
      } else if (this.compute == null) {
        throw new IllegalStateException("logic [reservation station] after compute.");
      } else if (!this.reads.isEmpty()) {
        throw new IllegalStateException("logic [reservation station] before reads.");
      } else if (this.writes.isEmpty()) {
        throw new IllegalStateException("logic [reservation station] after writes.");
      }

      this.reservationStation = new PipelineElem<>(currPart, rs, index);
    }

    private void handleStageBuiltinCall(
        PipelineElem<Stage> elem,
        MiaBuiltInCall call,
        int ordering
    ) {
      final var builtin = call.builtIn();

      impliedBuiltins(ordering);

      if (builtin == BuiltInTable.FETCH_NEXT) {
        if (this.fetch != null) {
          throw new IllegalStateException("Multiple fetchNext.");
        }

        if (this.decode == null) {
          throw new  IllegalStateException("Missing decode.");
        }

        this.fetch = elem;
      } else if (builtin == BuiltInTable.DECODE) {
        if (this.decode != null) {
          throw new IllegalStateException("Multiple decodes.");
        } else if (this.fetch != null) {
          throw new IllegalStateException("decode after fetchNext.");
        }

        this.decode = elem;
      } else if (builtin == BuiltInTable.INSTRUCTION_COMPUTE) {
        if (this.compute != null) {
          throw new IllegalStateException("Multiple computes.");
        }

        this.compute = elem;

      } else if (builtin == BuiltInTable.INSTRUCTION_VERIFY) {
        this.verify = elem;
      } else if (builtin == BuiltInTable.INSTRUCTION_READ
              || builtin == BuiltInTable.INSTRUCTION_READ_OR_FORWARD
              || builtin == BuiltInTable.INSTRUCTION_WRITE
              || builtin == BuiltInTable.INSTRUCTION_RESULTS
      ) {
        final boolean isRead = builtin == BuiltInTable.INSTRUCTION_READ
            || builtin == BuiltInTable.INSTRUCTION_READ_OR_FORWARD;

        final var dst = isRead ? reads : writes;

        final var tos = new ArrayList<Definition>(call.resources());
        tos.addAll(call.logic());

        for (var to : tos) {
          if (dst.put(to, elem) != null) {
            throw new IllegalStateException("Multiple %s to `%s`.".formatted(
                isRead ? "reads" : "writes", to.simpleName()
            ));
          }
        }
      }
    }

    private void impliedBuiltins(
        int ordering
    ) {
      if (ordering < 4) {
        if (ordering == 3 && verify != null) {
          throw new IllegalStateException("Multiple `verify` calls");
        } else if (writes.isEmpty()) {
          throw new IllegalStateException("Missing `write`.");
        }
      }

      if (ordering < 3) {
        if (ordering == 2 && compute != null) {
          throw new IllegalStateException("Multiple `compute` calls");
        } else if (verify == null) {
          verify = implicitCallDst;
        }
      }

      if (ordering < 2) {
        if (compute == null) {
          compute = implicitCallDst;
        }
      }

      if (ordering < 1) {
        if (reads.isEmpty()) {
          throw new RuntimeException("TODO: Create implicit reads.");
        }
      }

      if (ordering < 0) {
        if (ordering == -1 && decode != null) {
          throw new IllegalStateException("Multiple `decode` calls.");
        } else if (ordering == -2 && fetch != null) {
          throw new IllegalStateException("Multiple `fetchNext` calls.");
        }
      }
    }
  }
}
