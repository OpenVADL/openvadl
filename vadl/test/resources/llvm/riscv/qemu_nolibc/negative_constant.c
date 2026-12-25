// The expected value is loaded from memory, so that the same wrong constant
// cannot end up on both sides of the comparison.
volatile long expected = -70000;
volatile long actual;

int main() {
  actual = -70000;
  return actual ^ expected;
}
