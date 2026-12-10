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

package vadl.ast.nodes;

import java.util.function.Consumer;
import vadl.utils.SourceLocation;

/**
 * Repeats an element across the outermost dimension of the expected tensor type.
 *
 * <p>For example, {@code constant allOne : Bits<8><1> = (1, ...)} repeats {@code 1} eight times.
 */
public final class VariableTensorExpr extends Expr {
  public Expr element;
  public final SourceLocation loc;

  /**
   * Creates a tensor repetition expression.
   *
   * @param element the expression to repeat
   * @param loc the source location of the entire repetition expression
   */
  public VariableTensorExpr(Expr element, SourceLocation loc) {
    this.element = element;
    this.loc = loc;
  }

  @Override
  public <R> R accept(ExprVisitor<R> visitor) {
    return visitor.visit(this);
  }

  @Override
  public SourceLocation location() {
    return loc;
  }

  @Override
  public SyntaxType syntaxType() {
    return BasicSyntaxType.EX;
  }

  @Override
  public void prettyPrintExpr(int indent, StringBuilder builder, Precedence parentPrec) {
    builder.append("(");
    element.prettyPrintExpr(indent + 1, builder, Precedence.NoPrecedence);
    builder.append(", ...)");
  }

  @Override
  public void forEachChild(Consumer<Node> action) {
    super.forEachChild(action);
    action.accept(element);
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof VariableTensorExpr that && element.equals(that.element);
  }

  @Override
  public int hashCode() {
    return element.hashCode();
  }
}
