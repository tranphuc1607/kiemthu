# Chạy kiểm thử hộp trắng FitShoes và in báo cáo chi tiết.
#   .\test.bat                         -> chạy toàn bộ
#   .\test.bat OrderServiceTest        -> chạy một lớp
#   .\test.bat "OrderServiceTest#ao*"  -> chạy một nhóm ca theo tên
param([string]$Test = "")

$ErrorActionPreference = "Continue"
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
$inv = [Globalization.CultureInfo]::InvariantCulture

# ------------------------------------------------------------------ Maven
$mvn = Join-Path $env:USERPROFILE "tools\apache-maven-3.9.9\bin\mvn.cmd"
if (-not (Test-Path $mvn)) { $mvn = "mvn" }
$javaMajor = 0
try { $javaMajor = (Get-Command java -ErrorAction Stop).Version.Major } catch { }
if ($javaMajor -ge 26) {
    # tắt cảnh báo của chính Maven 3.9 trên JDK 26 (jansi/guava/sisu) - không liên quan dự án
    $env:MAVEN_OPTS = "--enable-native-access=ALL-UNNAMED --sun-misc-unsafe-memory-access=allow --enable-final-field-mutation=ALL-UNNAMED"
}

# xóa kết quả lần trước để báo cáo chỉ phản ánh lần chạy này
foreach ($p in "target\surefire-reports", "target\site\jacoco", "target\jacoco.exec") {
    if (Test-Path $p) { Remove-Item -Recurse -Force $p }
}
$log = Join-Path $root "target\test-output.log"
New-Item -ItemType Directory -Force (Split-Path $log) | Out-Null

$mvnArgs = @("test")
if ($Test) { $mvnArgs += "-Dtest=$Test" }

Write-Host ""
Write-Host "Đang chạy kiểm thử$(if ($Test) { " ($Test)" } else { ' (toàn bộ)' })..." -ForegroundColor Cyan
$sw = [Diagnostics.Stopwatch]::StartNew()
& $mvn @mvnArgs 2>&1 | ForEach-Object {
    $line = "$_"
    Add-Content -Path $log -Value $line -Encoding UTF8
    if ($line -match 'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+).* -- in com\.fitshoes\.(.+)$') {
        $bad = [int]$Matches[2] + [int]$Matches[3]
        $name = ($Matches[5] -split '\.')[-1]
        if ($bad -eq 0) { Write-Host ("  ✓ {0,-26} {1,3} ca" -f $name, $Matches[1]) -ForegroundColor Green }
        else { Write-Host ("  ✗ {0,-26} {1,3} ca, {2} lỗi" -f $name, $Matches[1], $bad) -ForegroundColor Red }
    } elseif ($line -match '^\[ERROR\] (COMPILATION ERROR|.*\.java:\[\d+,\d+\]|No tests matching|.*No tests were executed)') {
        Write-Host "  $line" -ForegroundColor Red
    }
}
$exit = $LASTEXITCODE
$sw.Stop()

# ------------------------------------------------------------------ đọc kết quả surefire
$suites = @()
$failed = @()
if (Test-Path "target\surefire-reports") {
    foreach ($f in Get-ChildItem "target\surefire-reports" -Filter "TEST-*.xml") {
        [xml]$x = Get-Content $f.FullName -Raw -Encoding UTF8
        $s = $x.testsuite
        $suites += [pscustomobject]@{
            Name     = ($s.name -split '\.')[-1]
            Tests    = [int]$s.tests
            Failures = [int]$s.failures
            Errors   = [int]$s.errors
            Skipped  = [int]$s.skipped
            Time     = [double]::Parse($s.time, $inv)
        }
        foreach ($tc in $s.testcase) {
            $fail = $tc.SelectSingleNode("failure")
            $problem = if ($fail) { $fail } else { $tc.SelectSingleNode("error") }
            if ($problem) {
                $msg = $problem.GetAttribute("message"); if (-not $msg) { $msg = $problem.GetAttribute("type") }
                $msg = ($msg -replace '\s+', ' ').Trim()
                if ($msg.Length -gt 160) { $msg = $msg.Substring(0, 157) + "..." }
                $failed += [pscustomobject]@{ Test = "$((($tc.GetAttribute('classname')) -split '\.')[-1]).$($tc.GetAttribute('name'))"; Kind = $(if ($fail) { "Sai kết quả" } else { "Lỗi khi chạy" }); Msg = $msg }
            }
        }
    }
}

$line = "=" * 78
Write-Host ""
Write-Host $line -ForegroundColor DarkGray
Write-Host " KẾT QUẢ KIỂM THỬ HỘP TRẮNG – FITSHOES" -ForegroundColor White
Write-Host (" Lúc: {0}   ·   JDK {1}   ·   Thời gian chạy: {2:N1} giây" -f (Get-Date -Format "dd/MM/yyyy HH:mm:ss"), $javaMajor, $sw.Elapsed.TotalSeconds) -ForegroundColor DarkGray
Write-Host $line -ForegroundColor DarkGray

if ($suites.Count -eq 0) {
    Write-Host ""
    Write-Host " Không có ca kiểm thử nào được chạy (lỗi biên dịch hoặc tên lớp/ca không tồn tại)." -ForegroundColor Red
    Write-Host " Xem log đầy đủ: $log" -ForegroundColor Yellow
    Write-Host ""
    exit 1
}

# ------------------------------------------------------------------ bảng theo lớp
Write-Host ""
Write-Host " 1. Kết quả theo lớp test" -ForegroundColor Cyan
Write-Host (" {0,-28}{1,7}{2,7}{3,7}{4,8}{5,12}" -f "Lớp test", "Số ca", "Đạt", "Lỗi", "Bỏ qua", "Thời gian") -ForegroundColor Gray
Write-Host (" " + "-" * 69) -ForegroundColor DarkGray
foreach ($s in $suites | Sort-Object Name) {
    $bad = $s.Failures + $s.Errors
    $pass = $s.Tests - $bad - $s.Skipped
    $color = if ($bad -gt 0) { "Red" } elseif ($s.Skipped -gt 0) { "Yellow" } else { "Green" }
    Write-Host (" {0,-28}{1,7}{2,7}{3,7}{4,8}{5,11:N2}s" -f $s.Name, $s.Tests, $pass, $bad, $s.Skipped, $s.Time) -ForegroundColor $color
}
$tTests = ($suites | Measure-Object Tests -Sum).Sum
$tBad = ($suites | Measure-Object Failures -Sum).Sum + ($suites | Measure-Object Errors -Sum).Sum
$tSkip = ($suites | Measure-Object Skipped -Sum).Sum
$tPass = $tTests - $tBad - $tSkip
$tTime = ($suites | Measure-Object Time -Sum).Sum
Write-Host (" " + "-" * 69) -ForegroundColor DarkGray
Write-Host (" {0,-28}{1,7}{2,7}{3,7}{4,8}{5,11:N2}s" -f "TỔNG ($($suites.Count) lớp)", $tTests, $tPass, $tBad, $tSkip, $tTime) -ForegroundColor White

# ------------------------------------------------------------------ ca lỗi
if ($failed.Count -gt 0) {
    Write-Host ""
    Write-Host " 2. Các ca KHÔNG ĐẠT ($($failed.Count))" -ForegroundColor Red
    $n = 0
    foreach ($f in $failed) {
        $n++
        Write-Host (" {0,2}. {1}  [{2}]" -f $n, $f.Test, $f.Kind) -ForegroundColor Red
        Write-Host ("     → {0}" -f $f.Msg) -ForegroundColor Yellow
    }
    Write-Host "     Chi tiết (stack trace): target\surefire-reports\<tên lớp>.txt" -ForegroundColor DarkGray
}

# ------------------------------------------------------------------ độ phủ
$csv = "target\site\jacoco\jacoco.csv"
Write-Host ""
Write-Host " $(if ($failed.Count -gt 0) { '3' } else { '2' }). Độ phủ mã (JaCoCo)" -ForegroundColor Cyan
if (-not (Test-Path $csv)) {
    Write-Host "    Không có số liệu độ phủ (Maven dừng trước bước tạo báo cáo vì có ca lỗi)." -ForegroundColor Yellow
} else {
    $rows = Import-Csv $csv
    $scope = @{ "service" = "nghiệp vụ"; "security" = "bảo mật"; "dto" = "dữ liệu vào"; "entity" = "thực thể";
                "controller" = "ngoài phạm vi unit test"; "config" = "ngoài phạm vi unit test";
                "exception" = "ngoài phạm vi unit test"; "fitshoes" = "ngoài phạm vi unit test" }
    $pct = { param($m, $c) if (($m + $c) -eq 0) { $null } else { 100.0 * $c / ($m + $c) } }
    $fmt = { param($m, $c) $p = & $pct $m $c; if ($null -eq $p) { "—" } else { "{0,5:N1}% ({1}/{2})" -f $p, $c, ($m + $c) } }
    Write-Host (" {0,-12}{1,-20}{2,-20}{3}" -f "Package", "Dòng", "Nhánh", "Ghi chú") -ForegroundColor Gray
    Write-Host (" " + "-" * 76) -ForegroundColor DarkGray
    $tLm = 0; $tLc = 0; $tBm = 0; $tBc = 0   # tổng dòng thiếu/đã phủ, nhánh thiếu/đã phủ
    foreach ($g in $rows | Group-Object { ($_.PACKAGE -split '\.')[-1] } | Sort-Object Name) {
        $lm = 0; $lc = 0; $bm = 0; $bc = 0
        foreach ($r in $g.Group) {
            $lm += [int]$r.LINE_MISSED; $lc += [int]$r.LINE_COVERED
            $bm += [int]$r.BRANCH_MISSED; $bc += [int]$r.BRANCH_COVERED
        }
        $tLm += $lm; $tLc += $lc; $tBm += $bm; $tBc += $bc
        $p = & $pct $lm $lc
        $note = $scope[$g.Name]
        $color = if ($note -eq "ngoài phạm vi unit test") { "DarkGray" } elseif ($p -ge 85) { "Green" } elseif ($p -ge 50) { "Yellow" } else { "Red" }
        Write-Host (" {0,-12}{1,-20}{2,-20}{3}" -f $g.Name, (& $fmt $lm $lc), (& $fmt $bm $bc), $note) -ForegroundColor $color
    }
    Write-Host (" " + "-" * 76) -ForegroundColor DarkGray
    Write-Host (" {0,-12}{1,-20}{2,-20}" -f "TOÀN DỰ ÁN", (& $fmt $tLm $tLc), (& $fmt $tBm $tBc)) -ForegroundColor White

    # lớp nghiệp vụ / bảo mật còn chưa phủ hết
    # LogService, OrderExpiryJob, RequestLogFilter: ngoài phạm vi unit test (kiểm khi chạy ứng dụng / tích hợp)
    $outOfScope = @("LogService", "OrderExpiryJob", "RequestLogFilter")
    $weak = $rows | Where-Object { $_.PACKAGE -match '\.(service|security)$' -and $_.CLASS -notmatch '\.' -and $outOfScope -notcontains $_.CLASS } | ForEach-Object {
        $lp = & $pct ([int]$_.LINE_MISSED) ([int]$_.LINE_COVERED); $bp = & $pct ([int]$_.BRANCH_MISSED) ([int]$_.BRANCH_COVERED)
        if (($null -ne $lp -and $lp -lt 90) -or ($null -ne $bp -and $bp -lt 85)) {
            [pscustomobject]@{ C = $_.CLASS; L = $lp; B = $bp }
        }
    }
    if ($weak) {
        Write-Host ""
        Write-Host "    Lớp nghiệp vụ/bảo mật dưới mục tiêu (≥ 90% dòng, ≥ 85% nhánh):" -ForegroundColor Yellow
        foreach ($w in $weak) {
            $lt = if ($null -eq $w.L) { "—" } else { "{0:N1}%" -f $w.L }; $bt = if ($null -eq $w.B) { "—" } else { "{0:N1}%" -f $w.B }
            Write-Host ("      • {0,-22} dòng {1,7}   nhánh {2,7}" -f $w.C, $lt, $bt) -ForegroundColor Yellow
        }
    }
}

# ------------------------------------------------------------------ kết luận
Write-Host ""
Write-Host $line -ForegroundColor DarkGray
if ($exit -eq 0 -and $tBad -eq 0) {
    Write-Host (" KẾT LUẬN: ĐẠT – {0}/{1} ca kiểm thử thành công{2}" -f $tPass, $tTests, $(if ($tSkip) { ", $tSkip ca bỏ qua" } else { "" })) -ForegroundColor Green
} else {
    Write-Host (" KẾT LUẬN: KHÔNG ĐẠT – {0}/{1} ca lỗi" -f $tBad, $tTests) -ForegroundColor Red
}
Write-Host $line -ForegroundColor DarkGray
if (Test-Path "target\site\jacoco\index.html") { Write-Host " Báo cáo độ phủ (mở bằng trình duyệt): $root\target\site\jacoco\index.html" -ForegroundColor DarkGray }
Write-Host " Log Maven đầy đủ: $log" -ForegroundColor DarkGray
Write-Host ""
if ($exit -ne 0 -or $tBad -gt 0) { exit 1 } else { exit 0 }
