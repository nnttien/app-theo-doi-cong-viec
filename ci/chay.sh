#!/usr/bin/env bash
# Chạy một lệnh; nếu hỏng thì đưa phần lỗi ra ghi chú của GitHub để đọc nhanh.
set -o pipefail
"$@" 2>&1 | tee /tmp/chay.log
code=$?
if [ $code -ne 0 ]; then
  { grep -nE '^e: |error:|FAILED|Exception|What went wrong|AssertionError|Error in|expected|Expected|: Error|at vn.deadline|warning:.*unresolved' /tmp/chay.log | cut -c1-300 | head -90; echo '--- cuối ---'; tail -40 /tmp/chay.log | cut -c1-300; } > /tmp/loi.txt
  msg=$(python3 -c "print(open('/tmp/loi.txt').read().replace('%','%25').replace('\r','').replace('\n','%0A'))")
  echo "::error title=$1 $2 $3::$msg"
fi
exit $code
