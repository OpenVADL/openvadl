#include "llvm/ADT/SmallVector.h"
#include "llvm/MC/MCRegister.h"
#include "llvm/MC/MCSubtargetInfo.h"
#include <cstdint>
#include <bitset>
#include "processornamevalueConstMatInt.h"
#include "processornamevalueDAGToDAGISel.h"
#include "processornamevalueRegisterInfo.h"
#include "processornamevalueSubTarget.h"

using namespace llvm;

namespace llvm::processornamevalueMatInt {
  InstSeq generateInstSeqImpl(int64_t Val, processornamevalueMatInt::InstSeq &Res ) {
    uint64_t uVal = Val;

    
    
    
    
    
    if(Val >= -2147483648 && Val <= 0) {
      // An only negative sequence negates the value itself, so it expects the absolute value.
      Res.emplace_back(processornamevalue::constMat1, -Val);
      return Res;
    }
    
    
    
    if(uVal >= 0 && uVal <= 4294967295) {
      Res.emplace_back(processornamevalue::constMat0, uVal);
      return Res;
    }
    
    
    

    llvm_unreachable("not supported immediate");
  }

  InstSeq generateInstSeq(int64_t Val) {
    processornamevalueMatInt::InstSeq Res;
    generateInstSeqImpl(Val, Res);
    return Res;
  }
}