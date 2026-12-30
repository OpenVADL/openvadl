// Adds constants that do not fit into the immediates of the AArch64 add instructions.
volatile long x = 1;
volatile long expected[] = {5001, -4};
volatile long actual[2];

int main() {
  actual[0] = x + 5000;
  actual[1] = x - 5;
  return (actual[0] ^ expected[0]) | (actual[1] ^ expected[1]);
}
