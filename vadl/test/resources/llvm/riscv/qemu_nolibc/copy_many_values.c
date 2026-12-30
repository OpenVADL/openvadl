// Copies numbers that are all in use at the same time, so the compiler needs many registers.
volatile long from[24] = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12,
                          13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24};
volatile long to[24];

int main() {
  long x[24];
#pragma unroll
  for (long i = 0; i < 24; i++) x[i] = from[i];
#pragma unroll
  for (long i = 0; i < 24; i++) to[i] = x[i];

  long wrong = 0;
#pragma unroll
  for (long i = 0; i < 24; i++) wrong |= to[i] ^ (i + 1);
  return wrong;
}
