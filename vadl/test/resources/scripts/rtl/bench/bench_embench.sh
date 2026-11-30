#!/bin/bash

# Preserve exit code when piping to tee
set -o pipefail

ELF_DIR="$1"
MAX_CYCLES="$2"
if [ -z "$MAX_CYCLES" ]; then
  MAX_CYCLES=1000000
fi

if [ -z "$ELF_DIR" ]; then
  echo "Usage: $0 <elf_directory> [max_cycles]"
  exit 1
fi

# Workdir is /rtl, where the OpenVADL 'rtl' output is mounted
cd /rtl

# Build the ElfSim Verilator simulator if not already built
if [ ! -d "build/elfsim" ]; then
  echo "Building ElfSim simulator..."
  sbt "testOnly ElfSimBuild"
fi

# Find the Verilator simulation binary
# The binary is at build/elfsim/{prefix}-{tag}/simulation
SIM_BINARY=$(find build/elfsim -name "simulation" -type f | head -n 1)

if [ -z "$SIM_BINARY" ]; then
  echo "ERROR: Could not find ElfSim Verilator binary in build/elfsim/"
  exit 1
fi

echo "Using simulator binary: $SIM_BINARY"

# Write CSV header
echo "benchmark,status,cycles" > /rtl/embench-results.csv

# Run each ELF binary through the simulator
for elf in "$ELF_DIR"/*; do
  [ -f "$elf" ] || continue
  
  name=$(basename "$elf")
  echo "Running benchmark: $name"
  
  # Run the simulator with the ELF file
  output=$("$SIM_BINARY" "+elf=$elf" "+run=$MAX_CYCLES" 2>&1)
  exit_code=$?
  
  # Parse results from output
  if echo "$output" | grep -q "ELFSIM_PASS"; then
    status="PASS"
    # Extract cycle count from the PASS message if available
    cycles=$(echo "$output" | grep -oE 'ELFSIM_PASS[0-9]*' | grep -oE '[0-9]+$' || echo "0")
    if [ -z "$cycles" ]; then
      cycles="0"
    fi
  elif echo "$output" | grep -q "ELFSIM_FAIL"; then
    status="FAIL"
    cycles="0"
  else
    status="TIMEOUT"
    cycles="$MAX_CYCLES"
  fi
  
  echo "$name,$status,$cycles" >> /rtl/embench-results.csv
  echo "  Result: $status (cycles: $cycles)"
done

echo ""
echo "Results written to /rtl/embench-results.csv"
cat /rtl/embench-results.csv
