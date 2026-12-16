package com.guardian.laporan.controller;

import com.guardian.laporan.repository.AdminConfigRepository;
import com.guardian.laporan.repository.LaporanRepository;
import com.guardian.laporan.repository.TokoRepository;
import com.guardian.laporan.service.ExcelReaderService;
import com.guardian.laporan.service.SupabaseStorageService;
import com.guardian.laporan.model.AdminConfig;
import com.guardian.laporan.model.Laporan;
import com.guardian.laporan.model.Toko;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpSession;

import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Controller
public class StoreController {

    @Autowired
    private ExcelReaderService excelReaderService;
    @Autowired
    private LaporanRepository laporanRepository;
    @Autowired
    private TokoRepository tokoRepository;
    @Autowired
    private AdminConfigRepository adminConfigRepository;
    @Autowired
    private SupabaseStorageService supabaseStorageService;

    @PostConstruct
    public void initDataAwal() {
        try {
            // Inisialisasi akun Area Manager default jika belum ada di database
            if (adminConfigRepository.count() == 0) {
                AdminConfig amDefault = new AdminConfig();
                amDefault.setUsername("effi");
                amDefault.setPassword("123");
                adminConfigRepository.save(amDefault);
            }

            // Inisialisasi data toko awal jika database kosong
            if (tokoRepository.count() == 0) {
                String[][] dataAwal = {
                        {"6082", "GUARDIAN BALIKPAPAN SUPERBLOCK", "guardian_superblock@dfiretailgroup.com"},
                        {"6548", "GUARDIAN BALIKPAPAN PLAZA", "grdbppn@dfiretailgroup.com"},
                        {"6574", "GUARDIAN HERO BALIKPAPAN FANTASI 2", "guardian_hfantasy@dfiretailgroup.com"},
                        {"6820", "GUARDIAN LIVING PLAZA BALIKPAPAN", "gpbalikp@dfiretailgroup.com"},
                        {"6866", "GUARDIAN MALL PENTACITY SHOPPING VENUE", "guardian_nak6866@dfiretailgroup.com"}
                };
                for (String[] t : dataAwal) {
                    Toko tokoBaru = new Toko();
                    tokoBaru.setStoreCode(t[0]);
                    tokoBaru.setStoreName(t[1]);
                    tokoBaru.setEmail(t[2]);
                    tokoBaru.setPassword("123456");
                    tokoRepository.save(tokoBaru);
                }
            } else {
                for (Toko t : tokoRepository.findAll()) {
                    if (t.getPassword() == null || t.getPassword().trim().isEmpty()) {
                        t.setPassword("123456");
                        tokoRepository.save(t);
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Init data awal dilewati: " + e.getMessage());
        }
    }

    @GetMapping("/")
    public String showLoginPage() {
        return "login";
    }

    @PostMapping("/proses-login")
    public String prosesLogin(@RequestParam("username") String username,
                              @RequestParam(value = "password", required = false) String password,
                              HttpSession session) {
        String cleanUser = username != null ? username.trim() : "";
        String cleanPass = password != null ? password.trim() : "";

        // 1. Cek Login Area Manager (AM) dari Database
        for (AdminConfig am : adminConfigRepository.findAll()) {
            if (am.getUsername() != null && am.getUsername().equalsIgnoreCase(cleanUser)) {
                String validAmPass = (am.getPassword() == null || am.getPassword().trim().isEmpty())
                        ? "123"
                        : am.getPassword().trim();
                if (validAmPass.equals(cleanPass)) {
                    session.setAttribute("role", "AM");
                    session.setAttribute("amUsername", am.getUsername());
                    session.setAttribute("isDefaultAmPassword", "123".equals(validAmPass));
                    return "redirect:/dashboard-am";
                }
            }
        }

        // 2. Cek Login Toko
        String cleanStoreCode = cleanUser.replaceFirst("^0+(?!$)", "").trim();
        Toko toko = tokoRepository.findById(cleanStoreCode).orElse(null);
        if (toko != null) {
            String validPassword = (toko.getPassword() == null || toko.getPassword().trim().isEmpty())
                    ? "123456"
                    : toko.getPassword().trim();

            if (validPassword.equals(cleanPass)) {
                session.setAttribute("storeCode", cleanStoreCode);
                session.setAttribute("role", "Store");
                session.setAttribute("isDefaultPassword", "123456".equals(validPassword));
                return "redirect:/form-laporan";
            }
        }
        return "redirect:/?error=Unauthorized";
    }

    // ==========================================
    // UBAH PASSWORD AREA MANAGER (AM)
    // ==========================================
    @PostMapping("/am/ubah-password")
    public String ubahPasswordAM(@RequestParam("oldPassword") String oldPassword,
                                 @RequestParam("newPassword") String newPassword,
                                 @RequestParam("confirmPassword") String confirmPassword,
                                 HttpSession session) {
        if (!"AM".equals(session.getAttribute("role"))) return "redirect:/";

        String amUsername = (String) session.getAttribute("amUsername");
        if (amUsername == null) amUsername = "effi";

        AdminConfig am = adminConfigRepository.findById(amUsername).orElse(null);
        if (am == null) {
            am = new AdminConfig();
            am.setUsername("effi");
            am.setPassword("123");
        }

        String currentPass = (am.getPassword() == null || am.getPassword().trim().isEmpty())
                ? "123"
                : am.getPassword().trim();

        if (!currentPass.equals(oldPassword != null ? oldPassword.trim() : "")) {
            return "redirect:/dashboard-am?pwError=Password+lama+AM+tidak+sesuai";
        }

        if (newPassword == null || newPassword.trim().length() < 4) {
            return "redirect:/dashboard-am?pwError=Password+baru+minimal+4+karakter";
        }

        if (!newPassword.trim().equals(confirmPassword != null ? confirmPassword.trim() : "")) {
            return "redirect:/dashboard-am?pwError=Konfirmasi+password+baru+tidak+cocok";
        }

        am.setPassword(newPassword.trim());
        adminConfigRepository.save(am);
        session.setAttribute("isDefaultAmPassword", "123".equals(newPassword.trim()));

        return "redirect:/dashboard-am?pwSuccess=Password+Area+Manager+berhasil+diubah";
    }

    // ==========================================
    // UBAH PASSWORD OLEH TOKO
    // ==========================================
    @PostMapping("/toko/ubah-password")
    public String ubahPasswordToko(@RequestParam("oldPassword") String oldPassword,
                                   @RequestParam("newPassword") String newPassword,
                                   @RequestParam("confirmPassword") String confirmPassword,
                                   HttpSession session) {
        String storeCode = (String) session.getAttribute("storeCode");
        if (storeCode == null) return "redirect:/";

        Toko toko = tokoRepository.findById(storeCode).orElse(null);
        if (toko == null) return "redirect:/";

        String currentPass = (toko.getPassword() == null || toko.getPassword().trim().isEmpty())
                ? "123456"
                : toko.getPassword().trim();

        if (!currentPass.equals(oldPassword != null ? oldPassword.trim() : "")) {
            return "redirect:/form-laporan?pwError=Password+lama+tidak+sesuai";
        }

        if (newPassword == null || newPassword.trim().length() < 4) {
            return "redirect:/form-laporan?pwError=Password+baru+minimal+4+karakter";
        }

        if (!newPassword.trim().equals(confirmPassword != null ? confirmPassword.trim() : "")) {
            return "redirect:/form-laporan?pwError=Konfirmasi+password+baru+tidak+cocok";
        }

        toko.setPassword(newPassword.trim());
        tokoRepository.save(toko);
        session.setAttribute("isDefaultPassword", "123456".equals(newPassword.trim()));

        return "redirect:/form-laporan?pwSuccess=Password+berhasil+diubah";
    }

    @GetMapping("/logout")
    public String logout(HttpSession session) {
        session.invalidate();
        return "redirect:/";
    }

    // Helper Filter Tanggal
    private boolean isMatchDateFilter(LocalDate tanggalInput, String filter, String startDate, String endDate) {
        if (tanggalInput == null) return false;

        boolean hasStart = startDate != null && !startDate.trim().isEmpty();
        boolean hasEnd = endDate != null && !endDate.trim().isEmpty();

        if (hasStart || hasEnd) {
            try {
                if (hasStart) {
                    LocalDate start = LocalDate.parse(startDate.trim());
                    if (tanggalInput.isBefore(start)) return false;
                }
                if (hasEnd) {
                    LocalDate end = LocalDate.parse(endDate.trim());
                    if (tanggalInput.isAfter(end)) return false;
                }
                return true;
            } catch (Exception e) {
                return true;
            }
        }

        LocalDate now = LocalDate.now();
        if ("mingguan".equalsIgnoreCase(filter)) {
            return !tanggalInput.isBefore(now.minusDays(7));
        } else if ("bulanan".equalsIgnoreCase(filter)) {
            return !tanggalInput.isBefore(now.minusDays(30));
        }
        return true;
    }

    // Helper Format Teks Periode untuk Header Excel
    private String buildPeriodeLabel(String filter, String startDate, String endDate) {
        Locale idLocale = new Locale("id", "ID");
        DateTimeFormatter fullFmt = DateTimeFormatter.ofPattern("d MMMM yyyy", idLocale);
        DateTimeFormatter dayFmt = DateTimeFormatter.ofPattern("d", idLocale);

        boolean hasStart = startDate != null && !startDate.trim().isEmpty();
        boolean hasEnd = endDate != null && !endDate.trim().isEmpty();

        try {
            if (hasStart && hasEnd) {
                LocalDate s = LocalDate.parse(startDate.trim());
                LocalDate e = LocalDate.parse(endDate.trim());
                if (s.getMonth() == e.getMonth() && s.getYear() == e.getYear()) {
                    return s.format(dayFmt) + " - " + e.format(fullFmt);
                }
                return s.format(fullFmt) + " - " + e.format(fullFmt);
            } else if (hasStart) {
                return "Mulai " + LocalDate.parse(startDate.trim()).format(fullFmt);
            } else if (hasEnd) {
                return "Sampai " + LocalDate.parse(endDate.trim()).format(fullFmt);
            } else if ("mingguan".equalsIgnoreCase(filter)) {
                LocalDate now = LocalDate.now();
                LocalDate s = now.minusDays(7);
                if (s.getMonth() == now.getMonth() && s.getYear() == now.getYear()) {
                    return s.format(dayFmt) + " - " + now.format(fullFmt);
                }
                return s.format(fullFmt) + " - " + now.format(fullFmt);
            } else if ("bulanan".equalsIgnoreCase(filter)) {
                LocalDate now = LocalDate.now();
                LocalDate s = now.minusDays(30);
                return s.format(fullFmt) + " - " + now.format(fullFmt);
            }
        } catch (Exception ignored) {
        }
        return "Semua Waktu";
    }

    // ==========================================
    // DASHBOARD AM - FILTER TANGGAL & REKAP LDC (DIKALI QTY)
    // ==========================================
    @GetMapping("/dashboard-am")
    public String dashboardAM(@RequestParam(value = "filter", defaultValue = "semua") String filter,
                              @RequestParam(value = "startDate", required = false) String startDate,
                              @RequestParam(value = "endDate", required = false) String endDate,
                              HttpSession session, Model model) {
        if (!"AM".equals(session.getAttribute("role"))) return "redirect:/";

        if ((startDate != null && !startDate.isEmpty()) || (endDate != null && !endDate.isEmpty())) {
            filter = "custom";
        }

        List<Laporan> semuaLaporan = laporanRepository.findAll();
        List<Laporan> laporanFiltered = new ArrayList<>();

        for (Laporan l : semuaLaporan) {
            if (isMatchDateFilter(l.getTanggalInput(), filter, startDate, endDate)) {
                laporanFiltered.add(l);
            }
        }

        double totalWO = 0, totalMarkdown = 0;
        double totalLdcWO = 0, totalLdcMarkdown = 0;

        Map<String, List<Laporan>> mapLaporanPerToko = new HashMap<>();
        Map<String, Double> mapTotalPerToko = new HashMap<>();
        Map<String, Double> mapTotalLdcPerToko = new HashMap<>();

        for (Laporan l : laporanFiltered) {
            int qty = l.getQty();
            double totalHargaItem = (l.getHarga() != null ? l.getHarga() : 0) * qty;
            double totalLdcItem = (l.getLdc() != null ? l.getLdc() : 0) * qty;

            if ("Write Off".equalsIgnoreCase(l.getJenisAjuan())) {
                totalWO += totalHargaItem;
                totalLdcWO += totalLdcItem;
            } else if ("Markdown".equalsIgnoreCase(l.getJenisAjuan())) {
                totalMarkdown += totalHargaItem;
                totalLdcMarkdown += totalLdcItem;
            }

            String store = l.getStoreCode();
            mapLaporanPerToko.putIfAbsent(store, new ArrayList<>());
            mapLaporanPerToko.get(store).add(l);

            mapTotalPerToko.put(store, mapTotalPerToko.getOrDefault(store, 0.0) + totalHargaItem);
            mapTotalLdcPerToko.put(store, mapTotalLdcPerToko.getOrDefault(store, 0.0) + totalLdcItem);
        }

        Map<String, String> mapNamaToko = new HashMap<>();
        for (Toko t : tokoRepository.findAll()) {
            mapNamaToko.put(t.getStoreCode(), t.getStoreName());
        }

        model.addAttribute("totalWO", totalWO);
        model.addAttribute("totalMarkdown", totalMarkdown);
        model.addAttribute("totalLdcWO", totalLdcWO);
        model.addAttribute("totalLdcMarkdown", totalLdcMarkdown);
        model.addAttribute("mapLaporanPerToko", mapLaporanPerToko);
        model.addAttribute("mapTotalPerToko", mapTotalPerToko);
        model.addAttribute("mapTotalLdcPerToko", mapTotalLdcPerToko);
        model.addAttribute("mapNamaToko", mapNamaToko);
        model.addAttribute("listToko", tokoRepository.findAll());
        model.addAttribute("currentFilter", filter);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("isDefaultAmPassword", Boolean.TRUE.equals(session.getAttribute("isDefaultAmPassword")));

        return "dashboard-am";
    }

    @PostMapping("/am/tambah-toko")
    public String simpanToko(@RequestParam("storeCode") String storeCode,
                             @RequestParam("storeName") String storeName,
                             @RequestParam("email") String email, HttpSession session) {
        if (!"AM".equals(session.getAttribute("role"))) return "redirect:/";
        String cleanCode = storeCode.trim();
        Toko existing = tokoRepository.findById(cleanCode).orElse(null);

        Toko t = (existing != null) ? existing : new Toko();
        t.setStoreCode(cleanCode);
        t.setStoreName(storeName.trim());
        t.setEmail(email.trim());
        if (t.getPassword() == null || t.getPassword().trim().isEmpty()) {
            t.setPassword("123456");
        }
        tokoRepository.save(t);
        return "redirect:/dashboard-am";
    }

    @GetMapping("/am/reset-password/{id}")
    public String resetPasswordToko(@PathVariable("id") String id, HttpSession session) {
        if (!"AM".equals(session.getAttribute("role"))) return "redirect:/";
        Toko t = tokoRepository.findById(id).orElse(null);
        if (t != null) {
            t.setPassword("123456");
            tokoRepository.save(t);
        }
        return "redirect:/dashboard-am?pwSuccess=Password+toko+" + id + "+direset+ke+123456";
    }

    @GetMapping("/am/hapus-toko/{id}")
    public String hapusToko(@PathVariable("id") String id, HttpSession session) {
        if (!"AM".equals(session.getAttribute("role"))) return "redirect:/";
        tokoRepository.deleteById(id);
        return "redirect:/dashboard-am";
    }

    // ==========================================
    // EXPORT EXCEL AM (SHEET 1: SUMMARY AREA | SHEET 2: WRITE OFF | SHEET 3: MARKDOWN)
    // ==========================================
    @GetMapping("/am/export-excel")
    public ResponseEntity<byte[]> exportToExcelAM(@RequestParam(value = "filter", defaultValue = "semua") String filter,
                                                  @RequestParam(value = "startDate", required = false) String startDate,
                                                  @RequestParam(value = "endDate", required = false) String endDate,
                                                  HttpSession session) {
        if (!"AM".equals(session.getAttribute("role"))) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        List<Laporan> filteredList = new ArrayList<>();
        List<Laporan> writeOffList = new ArrayList<>();
        List<Laporan> markdownList = new ArrayList<>();

        for (Laporan lap : laporanRepository.findAll()) {
            if (isMatchDateFilter(lap.getTanggalInput(), filter, startDate, endDate)) {
                filteredList.add(lap);
                if ("Write Off".equalsIgnoreCase(lap.getJenisAjuan())) {
                    writeOffList.add(lap);
                } else if ("Markdown".equalsIgnoreCase(lap.getJenisAjuan())) {
                    markdownList.add(lap);
                }
            }
        }

        List<Toko> allToko = tokoRepository.findAll();
        Map<String, String> mapNamaToko = new HashMap<>();
        for (Toko t : allToko) {
            mapNamaToko.put(t.getStoreCode(), t.getStoreName());
        }

        Map<String, Double> approvedWoPerToko = new HashMap<>();
        Map<String, Double> approvedMdPerToko = new HashMap<>();

        for (Laporan lap : filteredList) {
            if ("Approved".equalsIgnoreCase(lap.getStatusApprove())) {
                String code = lap.getStoreCode();
                double totalLdc = (lap.getLdc() != null ? lap.getLdc() : 0.0) * lap.getQty();

                if ("Write Off".equalsIgnoreCase(lap.getJenisAjuan())) {
                    approvedWoPerToko.put(code, approvedWoPerToko.getOrDefault(code, 0.0) + totalLdc);
                } else if ("Markdown".equalsIgnoreCase(lap.getJenisAjuan())) {
                    approvedMdPerToko.put(code, approvedMdPerToko.getOrDefault(code, 0.0) + totalLdc);
                }
            }
        }

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            DataFormat dataFormat = workbook.createDataFormat();
            short numFmt = dataFormat.getFormat("#,##0");

            Font boldFont = workbook.createFont();
            boldFont.setBold(true);

            Font normalFont = workbook.createFont();
            normalFont.setBold(false);

            CellStyle periodeStyle = workbook.createCellStyle();
            periodeStyle.setFont(normalFont);

            CellStyle goldHeaderStyle = workbook.createCellStyle();
            goldHeaderStyle.setFont(boldFont);
            goldHeaderStyle.setFillForegroundColor(IndexedColors.GOLD.getIndex());
            goldHeaderStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            goldHeaderStyle.setAlignment(HorizontalAlignment.CENTER);
            goldHeaderStyle.setVerticalAlignment(VerticalAlignment.CENTER);
            setThinBorders(goldHeaderStyle);

            CellStyle goldTotalNumStyle = workbook.createCellStyle();
            goldTotalNumStyle.setFont(boldFont);
            goldTotalNumStyle.setFillForegroundColor(IndexedColors.GOLD.getIndex());
            goldTotalNumStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            goldTotalNumStyle.setAlignment(HorizontalAlignment.RIGHT);
            goldTotalNumStyle.setDataFormat(numFmt);
            setThinBorders(goldTotalNumStyle);

            CellStyle centerCellStyle = workbook.createCellStyle();
            centerCellStyle.setAlignment(HorizontalAlignment.CENTER);
            setThinBorders(centerCellStyle);

            CellStyle leftCellStyle = workbook.createCellStyle();
            leftCellStyle.setAlignment(HorizontalAlignment.LEFT);
            setThinBorders(leftCellStyle);

            CellStyle numCellStyle = workbook.createCellStyle();
            numCellStyle.setAlignment(HorizontalAlignment.RIGHT);
            numCellStyle.setDataFormat(numFmt);
            setThinBorders(numCellStyle);

            String periodeLabel = buildPeriodeLabel(filter, startDate, endDate);

            // SHEET 1: SUMMARY AREA
            Sheet summarySheet = workbook.createSheet("Summary Area");

            Row rowPeriode = summarySheet.createRow(0);
            Cell cellPeriode = rowPeriode.createCell(0);
            cellPeriode.setCellValue("PERIODE : " + periodeLabel);
            cellPeriode.setCellStyle(periodeStyle);

            String[] summaryHeaders = {"No", "Code", "Store", "Ajuan WO", "Ajuan Markdown 50%", "Total"};
            int[] summaryWidths = {6, 10, 42, 18, 22, 18};
            Row rowHeader = summarySheet.createRow(1);
            rowHeader.setHeightInPoints(22);
            for (int i = 0; i < summaryHeaders.length; i++) {
                Cell c = rowHeader.createCell(i);
                c.setCellValue(summaryHeaders[i]);
                c.setCellStyle(goldHeaderStyle);
                summarySheet.setColumnWidth(i, summaryWidths[i] * 256);
            }

            int rowIdx = 2;
            int noUrut = 1;
            for (Toko toko : allToko) {
                Row row = summarySheet.createRow(rowIdx);
                int excelRowNum = rowIdx + 1;

                String code = toko.getStoreCode();
                double woVal = approvedWoPerToko.getOrDefault(code, 0.0);
                double mdVal = approvedMdPerToko.getOrDefault(code, 0.0);

                Cell cNo = row.createCell(0);
                cNo.setCellValue(noUrut++);
                cNo.setCellStyle(centerCellStyle);

                Cell cCode = row.createCell(1);
                cCode.setCellValue(code);
                cCode.setCellStyle(centerCellStyle);

                Cell cStore = row.createCell(2);
                cStore.setCellValue(toko.getStoreName());
                cStore.setCellStyle(leftCellStyle);

                Cell cWo = row.createCell(3);
                cWo.setCellStyle(numCellStyle);
                if (woVal > 0) {
                    cWo.setCellValue(woVal);
                }

                Cell cMd = row.createCell(4);
                cMd.setCellStyle(numCellStyle);
                if (mdVal > 0) {
                    cMd.setCellValue(mdVal);
                }

                Cell cTotal = row.createCell(5);
                cTotal.setCellFormula("SUM(D" + excelRowNum + ":E" + excelRowNum + ")");
                cTotal.setCellStyle(numCellStyle);

                rowIdx++;
            }

            int lastDataExcelRow = rowIdx;
            Row totalRow = summarySheet.createRow(rowIdx);
            totalRow.setHeightInPoints(22);

            for (int col = 0; col <= 2; col++) {
                Cell c = totalRow.createCell(col);
                if (col == 0) c.setCellValue("TOTAL");
                c.setCellStyle(goldHeaderStyle);
            }
            summarySheet.addMergedRegion(new CellRangeAddress(rowIdx, rowIdx, 0, 2));

            Cell cellTotalWo = totalRow.createCell(3);
            cellTotalWo.setCellStyle(goldTotalNumStyle);
            if (lastDataExcelRow >= 3) {
                cellTotalWo.setCellFormula("SUM(D3:D" + lastDataExcelRow + ")");
            } else {
                cellTotalWo.setCellValue(0);
            }

            Cell cellTotalMd = totalRow.createCell(4);
            cellTotalMd.setCellStyle(goldTotalNumStyle);
            if (lastDataExcelRow >= 3) {
                cellTotalMd.setCellFormula("SUM(E3:E" + lastDataExcelRow + ")");
            } else {
                cellTotalMd.setCellValue(0);
            }

            Cell cellGrandTotal = totalRow.createCell(5);
            cellGrandTotal.setCellStyle(goldTotalNumStyle);
            if (lastDataExcelRow >= 3) {
                cellGrandTotal.setCellFormula("SUM(F3:F" + lastDataExcelRow + ")");
            } else {
                cellGrandTotal.setCellValue(0);
            }

            // SHEET 2: WRITE OFF (Terpisah & Berisi Link Foto)
            Sheet woSheet = workbook.createSheet("Write Off");
            populateDetailSheet(woSheet, workbook, writeOffList, mapNamaToko, "WRITE OFF", periodeLabel);

            // SHEET 3: MARKDOWN (Terpisah & Berisi Link Foto)
            Sheet mdSheet = workbook.createSheet("Markdown");
            populateDetailSheet(mdSheet, workbook, markdownList, mapNamaToko, "MARKDOWN", periodeLabel);

            workbook.setForceFormulaRecalculation(true);
            workbook.write(out);
            byte[] bytes = out.toByteArray();

            String label = (startDate != null && !startDate.isEmpty()) ? startDate + "_sd_" + endDate : filter;
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            headers.setContentDispositionFormData("attachment", "Summary_Laporan_Area_" + label + ".xlsx");
            headers.setContentLength(bytes.length);

            return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    private void setThinBorders(CellStyle style) {
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
    }

    private void populateDetailSheet(Sheet sheet, Workbook workbook, List<Laporan> listData,
                                     Map<String, String> mapNamaToko, String kategoriJudul, String periodeLabel) {
        DataFormat dataFormat = workbook.createDataFormat();
        short numFmt = dataFormat.getFormat("#,##0");

        Font boldFont = workbook.createFont();
        boldFont.setBold(true);

        Font linkFont = workbook.createFont();
        linkFont.setUnderline(Font.U_SINGLE);
        linkFont.setColor(IndexedColors.BLUE.getIndex());

        CellStyle infoStyle = workbook.createCellStyle();
        infoStyle.setFont(boldFont);

        CellStyle headerStyle = workbook.createCellStyle();
        headerStyle.setFont(boldFont);
        headerStyle.setFillForegroundColor(IndexedColors.GOLD.getIndex());
        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        headerStyle.setAlignment(HorizontalAlignment.CENTER);
        headerStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        setThinBorders(headerStyle);

        CellStyle centerStyle = workbook.createCellStyle();
        centerStyle.setAlignment(HorizontalAlignment.CENTER);
        setThinBorders(centerStyle);

        CellStyle leftStyle = workbook.createCellStyle();
        leftStyle.setAlignment(HorizontalAlignment.LEFT);
        setThinBorders(leftStyle);

        CellStyle numStyle = workbook.createCellStyle();
        numStyle.setAlignment(HorizontalAlignment.RIGHT);
        numStyle.setDataFormat(numFmt);
        setThinBorders(numStyle);

        CellStyle totalLabelStyle = workbook.createCellStyle();
        totalLabelStyle.setFont(boldFont);
        totalLabelStyle.setFillForegroundColor(IndexedColors.GOLD.getIndex());
        totalLabelStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        totalLabelStyle.setAlignment(HorizontalAlignment.CENTER);
        setThinBorders(totalLabelStyle);

        CellStyle totalNumStyle = workbook.createCellStyle();
        totalNumStyle.setFont(boldFont);
        totalNumStyle.setFillForegroundColor(IndexedColors.GOLD.getIndex());
        totalNumStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        totalNumStyle.setAlignment(HorizontalAlignment.RIGHT);
        totalNumStyle.setDataFormat(numFmt);
        setThinBorders(totalNumStyle);

        CellStyle linkStyle = workbook.createCellStyle();
        linkStyle.setFont(linkFont);
        linkStyle.setAlignment(HorizontalAlignment.LEFT);
        setThinBorders(linkStyle);

        Row titleRow = sheet.createRow(0);
        Cell titleCell = titleRow.createCell(0);
        titleCell.setCellValue("DETAIL AJUAN " + kategoriJudul + " | PERIODE: " + periodeLabel);
        titleCell.setCellStyle(infoStyle);

        String[] columns = {
                "No", "Tanggal", "Kode Toko", "Nama Toko", "PLU / Article", "Nama Barang",
                "Expired Date", "Qty", "LDC Satuan", "Total LDC", "Harga Satuan (RSP)", "Total Harga",
                "Keterangan Rusak", "Pengaju", "Status", "Reason Reject", "Link Foto Barang"
        };
        int[] colWidths = {6, 13, 12, 32, 15, 35, 14, 8, 15, 16, 18, 18, 28, 18, 13, 25, 45};

        Row header = sheet.createRow(1);
        header.setHeightInPoints(22);
        for (int i = 0; i < columns.length; i++) {
            Cell cell = header.createCell(i);
            cell.setCellValue(columns[i]);
            cell.setCellStyle(headerStyle);
            sheet.setColumnWidth(i, colWidths[i] * 256);
        }

        CreationHelper createHelper = workbook.getCreationHelper();
        int rowNum = 2;
        int noUrut = 1;

        for (Laporan lap : listData) {
            Row row = sheet.createRow(rowNum);
            int excelRow = rowNum + 1;
            int qty = lap.getQty();
            double ldcSatuan = lap.getLdc() != null ? lap.getLdc() : 0.0;
            double hargaSatuan = lap.getHarga() != null ? lap.getHarga() : 0.0;

            Cell cNo = row.createCell(0);
            cNo.setCellValue(noUrut++);
            cNo.setCellStyle(centerStyle);

            Cell cTgl = row.createCell(1);
            cTgl.setCellValue(lap.getTanggalInput() != null ? lap.getTanggalInput().toString() : "-");
            cTgl.setCellStyle(centerStyle);

            Cell cKode = row.createCell(2);
            cKode.setCellValue(lap.getStoreCode() != null ? lap.getStoreCode() : "-");
            cKode.setCellStyle(centerStyle);

            Cell cToko = row.createCell(3);
            cToko.setCellValue(mapNamaToko.getOrDefault(lap.getStoreCode(), "Toko Tidak Dikenal"));
            cToko.setCellStyle(leftStyle);

            Cell cPlu = row.createCell(4);
            cPlu.setCellValue(lap.getPlu() != null ? lap.getPlu() : "-");
            cPlu.setCellStyle(centerStyle);

            Cell cBarang = row.createCell(5);
            cBarang.setCellValue(lap.getNamaBarang() != null ? lap.getNamaBarang() : "-");
            cBarang.setCellStyle(leftStyle);

            Cell cExp = row.createCell(6);
            cExp.setCellValue((lap.getExpiredDate() != null && !lap.getExpiredDate().isEmpty()) ? lap.getExpiredDate() : "-");
            cExp.setCellStyle(centerStyle);

            Cell cQty = row.createCell(7);
            cQty.setCellValue(qty);
            cQty.setCellStyle(numStyle);

            Cell cLdc = row.createCell(8);
            cLdc.setCellValue(ldcSatuan);
            cLdc.setCellStyle(numStyle);

            // Kolom J (index 9): Total LDC = Qty (H) * LDC Satuan (I)
            Cell cTotalLdc = row.createCell(9);
            cTotalLdc.setCellFormula("H" + excelRow + "*I" + excelRow);
            cTotalLdc.setCellStyle(numStyle);

            Cell cHarga = row.createCell(10);
            cHarga.setCellValue(hargaSatuan);
            cHarga.setCellStyle(numStyle);

            // Kolom L (index 11): Total Harga = Qty (H) * Harga Satuan (K)
            Cell cTotalHarga = row.createCell(11);
            cTotalHarga.setCellFormula("H" + excelRow + "*K" + excelRow);
            cTotalHarga.setCellStyle(numStyle);

            Cell cKet = row.createCell(12);
            cKet.setCellValue(lap.getKeterangan() != null ? lap.getKeterangan() : "-");
            cKet.setCellStyle(leftStyle);

            Cell cPengaju = row.createCell(13);
            cPengaju.setCellValue(lap.getNamaPengaju() != null ? lap.getNamaPengaju() : "-");
            cPengaju.setCellStyle(leftStyle);

            Cell cStatus = row.createCell(14);
            cStatus.setCellValue(lap.getStatusApprove() != null ? lap.getStatusApprove() : "-");
            cStatus.setCellStyle(centerStyle);

            Cell cReject = row.createCell(15);
            cReject.setCellValue((lap.getRejectReason() != null && !lap.getRejectReason().isEmpty()) ? lap.getRejectReason() : "-");
            cReject.setCellStyle(leftStyle);

            // Kolom Q (index 16): Link Foto Barang (Hyperlink agar file tetap ringan)
            Cell cFoto = row.createCell(16);
            String fotoUrl = lap.getFotoPath();
            if (fotoUrl != null && (fotoUrl.startsWith("http://") || fotoUrl.startsWith("https://"))) {
                cFoto.setCellValue(fotoUrl);
                try {
                    Hyperlink hyperlink = createHelper.createHyperlink(HyperlinkType.URL);
                    hyperlink.setAddress(fotoUrl);
                    cFoto.setHyperlink(hyperlink);
                    cFoto.setCellStyle(linkStyle);
                } catch (Exception e) {
                    cFoto.setCellStyle(leftStyle);
                }
            } else {
                cFoto.setCellValue("-");
                cFoto.setCellStyle(centerStyle);
            }

            rowNum++;
        }

        // Baris TOTAL di bagian bawah sheet
        int lastDataRow = rowNum;
        Row totalRow = sheet.createRow(rowNum);
        totalRow.setHeightInPoints(22);

        for (int col = 0; col <= 6; col++) {
            Cell c = totalRow.createCell(col);
            if (col == 0) c.setCellValue("TOTAL " + kategoriJudul);
            c.setCellStyle(totalLabelStyle);
        }
        sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 0, 6));

        Cell cSumQty = totalRow.createCell(7);
        cSumQty.setCellStyle(totalNumStyle);
        cSumQty.setCellFormula(lastDataRow >= 3 ? "SUM(H3:H" + lastDataRow + ")" : "0");

        Cell cBlankLdc = totalRow.createCell(8);
        cBlankLdc.setCellStyle(totalLabelStyle);

        Cell cSumTotalLdc = totalRow.createCell(9);
        cSumTotalLdc.setCellStyle(totalNumStyle);
        cSumTotalLdc.setCellFormula(lastDataRow >= 3 ? "SUM(J3:J" + lastDataRow + ")" : "0");

        Cell cBlankHarga = totalRow.createCell(10);
        cBlankHarga.setCellStyle(totalLabelStyle);

        Cell cSumTotalHarga = totalRow.createCell(11);
        cSumTotalHarga.setCellStyle(totalNumStyle);
        cSumTotalHarga.setCellFormula(lastDataRow >= 3 ? "SUM(L3:L" + lastDataRow + ")" : "0");

        for (int col = 12; col <= 16; col++) {
            Cell c = totalRow.createCell(col);
            c.setCellStyle(totalLabelStyle);
        }
    }

    // ==========================================
    // EXPORT EXCEL KHUSUS TOKO (SHEET 1: SUMMARY TOKO | SHEET 2: WRITE OFF | SHEET 3: MARKDOWN)
    // ==========================================
    @GetMapping("/toko/export-excel")
    public ResponseEntity<byte[]> exportToExcelToko(@RequestParam(value = "startDate", required = false) String startDate,
                                                    @RequestParam(value = "endDate", required = false) String endDate,
                                                    HttpSession session) {
        String storeCode = (String) session.getAttribute("storeCode");
        if (storeCode == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        List<Laporan> writeOffList = new ArrayList<>();
        List<Laporan> markdownList = new ArrayList<>();

        int qtyWo = 0, qtyMd = 0;
        double ldcWo = 0.0, ldcMd = 0.0;
        double hargaWo = 0.0, hargaMd = 0.0;

        for (Laporan lap : laporanRepository.findAll()) {
            if (storeCode.equals(lap.getStoreCode()) &&
                    isMatchDateFilter(lap.getTanggalInput(), "semua", startDate, endDate)) {
                int q = lap.getQty();
                double ldcTotal = (lap.getLdc() != null ? lap.getLdc() : 0.0) * q;
                double hargaTotal = (lap.getHarga() != null ? lap.getHarga() : 0.0) * q;

                if ("Write Off".equalsIgnoreCase(lap.getJenisAjuan())) {
                    writeOffList.add(lap);
                    qtyWo += q;
                    ldcWo += ldcTotal;
                    hargaWo += hargaTotal;
                } else if ("Markdown".equalsIgnoreCase(lap.getJenisAjuan())) {
                    markdownList.add(lap);
                    qtyMd += q;
                    ldcMd += ldcTotal;
                    hargaMd += hargaTotal;
                }
            }
        }

        Map<String, String> mapNamaToko = new HashMap<>();
        for (Toko t : tokoRepository.findAll()) {
            mapNamaToko.put(t.getStoreCode(), t.getStoreName());
        }

        String namaToko = mapNamaToko.getOrDefault(storeCode, storeCode);
        String periodeLabel = buildPeriodeLabel("semua", startDate, endDate);

        try (Workbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            DataFormat dataFormat = workbook.createDataFormat();
            short numFmt = dataFormat.getFormat("#,##0");

            Font boldFont = workbook.createFont();
            boldFont.setBold(true);

            CellStyle titleStyle = workbook.createCellStyle();
            titleStyle.setFont(boldFont);

            CellStyle goldHeaderStyle = workbook.createCellStyle();
            goldHeaderStyle.setFont(boldFont);
            goldHeaderStyle.setFillForegroundColor(IndexedColors.GOLD.getIndex());
            goldHeaderStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            goldHeaderStyle.setAlignment(HorizontalAlignment.CENTER);
            setThinBorders(goldHeaderStyle);

            CellStyle leftStyle = workbook.createCellStyle();
            leftStyle.setAlignment(HorizontalAlignment.LEFT);
            setThinBorders(leftStyle);

            CellStyle numStyle = workbook.createCellStyle();
            numStyle.setAlignment(HorizontalAlignment.RIGHT);
            numStyle.setDataFormat(numFmt);
            setThinBorders(numStyle);

            CellStyle goldNumStyle = workbook.createCellStyle();
            goldNumStyle.setFont(boldFont);
            goldNumStyle.setFillForegroundColor(IndexedColors.GOLD.getIndex());
            goldNumStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            goldNumStyle.setAlignment(HorizontalAlignment.RIGHT);
            goldNumStyle.setDataFormat(numFmt);
            setThinBorders(goldNumStyle);

            // SHEET 1: SUMMARY TOKO
            Sheet summarySheet = workbook.createSheet("Summary Toko");
            Row r0 = summarySheet.createRow(0);
            Cell c0 = r0.createCell(0);
            c0.setCellValue("SUMMARY LAPORAN TOKO: " + storeCode + " - " + namaToko + " (" + periodeLabel + ")");
            c0.setCellStyle(titleStyle);

            String[] headersSum = {"Jenis Ajuan", "Total Qty", "Total LDC (Beli)", "Total Harga (Jual)"};
            int[] widthsSum = {24, 14, 20, 20};
            Row rHeader = summarySheet.createRow(2);
            rHeader.setHeightInPoints(22);
            for (int i = 0; i < headersSum.length; i++) {
                Cell cell = rHeader.createCell(i);
                cell.setCellValue(headersSum[i]);
                cell.setCellStyle(goldHeaderStyle);
                summarySheet.setColumnWidth(i, widthsSum[i] * 256);
            }

            Row rWo = summarySheet.createRow(3);
            rWo.createCell(0).setCellValue("Write Off");
            rWo.getCell(0).setCellStyle(leftStyle);
            rWo.createCell(1).setCellValue(qtyWo);
            rWo.getCell(1).setCellStyle(numStyle);
            rWo.createCell(2).setCellValue(ldcWo);
            rWo.getCell(2).setCellStyle(numStyle);
            rWo.createCell(3).setCellValue(hargaWo);
            rWo.getCell(3).setCellStyle(numStyle);

            Row rMd = summarySheet.createRow(4);
            rMd.createCell(0).setCellValue("Markdown");
            rMd.getCell(0).setCellStyle(leftStyle);
            rMd.createCell(1).setCellValue(qtyMd);
            rMd.getCell(1).setCellStyle(numStyle);
            rMd.createCell(2).setCellValue(ldcMd);
            rMd.getCell(2).setCellStyle(numStyle);
            rMd.createCell(3).setCellValue(hargaMd);
            rMd.getCell(3).setCellStyle(numStyle);

            Row rTot = summarySheet.createRow(5);
            rTot.setHeightInPoints(22);
            rTot.createCell(0).setCellValue("TOTAL");
            rTot.getCell(0).setCellStyle(goldHeaderStyle);
            rTot.createCell(1).setCellFormula("SUM(B4:B5)");
            rTot.getCell(1).setCellStyle(goldNumStyle);
            rTot.createCell(2).setCellFormula("SUM(C4:C5)");
            rTot.getCell(2).setCellStyle(goldNumStyle);
            rTot.createCell(3).setCellFormula("SUM(D4:D5)");
            rTot.getCell(3).setCellStyle(goldNumStyle);

            // SHEET 2: WRITE OFF
            Sheet woSheet = workbook.createSheet("Write Off");
            populateDetailSheet(woSheet, workbook, writeOffList, mapNamaToko, "WRITE OFF", periodeLabel);

            // SHEET 3: MARKDOWN
            Sheet mdSheet = workbook.createSheet("Markdown");
            populateDetailSheet(mdSheet, workbook, markdownList, mapNamaToko, "MARKDOWN", periodeLabel);

            workbook.setForceFormulaRecalculation(true);
            workbook.write(out);
            byte[] bytes = out.toByteArray();

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            headers.setContentDispositionFormData("attachment", "Laporan_Toko_" + storeCode + ".xlsx");
            headers.setContentLength(bytes.length);

            return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    // ==========================================
    // DOWNLOAD TEMPLATE BERITA ACARA (.XLSM MACRO)
    // ==========================================
    @GetMapping("/berita-acara/download-template")
    public ResponseEntity<byte[]> downloadTemplateBeritaAcara(HttpSession session) {
        String storeCode = (String) session.getAttribute("storeCode");
        if (storeCode == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        ClassPathResource resource = new ClassPathResource("data/FORMAT BERITA ACARA PEMUSNAHAN BARANG.xlsm");
        try (InputStream is = resource.getInputStream()) {
            byte[] fileBytes = is.readAllBytes();

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/vnd.ms-excel.sheet.macroEnabled.12"));
            headers.setContentDispositionFormData("attachment", "Template_Berita_Acara_Pemusnahan.xlsm");
            headers.setContentLength(fileBytes.length);

            return new ResponseEntity<>(fileBytes, headers, HttpStatus.OK);
        } catch (Exception e) {
            e.printStackTrace();
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    // APPROVE & REJECT DENGAN REASON
    @GetMapping("/approve/{id}")
    public String approveLaporan(@PathVariable("id") Long id, HttpSession session) {
        if (!"AM".equals(session.getAttribute("role"))) return "redirect:/";
        Laporan laporan = laporanRepository.findById(id).orElse(null);
        if (laporan != null) {
            laporan.setStatusApprove("Approved");
            laporan.setRejectReason(null);
            laporanRepository.save(laporan);
        }
        return "redirect:/dashboard-am";
    }

    @GetMapping("/approve-all/{storeCode}")
    public String approveAllByStore(@PathVariable("storeCode") String storeCode,
                                    @RequestParam(value = "filter", defaultValue = "semua") String filter,
                                    @RequestParam(value = "startDate", required = false) String startDate,
                                    @RequestParam(value = "endDate", required = false) String endDate,
                                    HttpSession session) {
        if (!"AM".equals(session.getAttribute("role"))) return "redirect:/";

        if ((startDate != null && !startDate.isEmpty()) || (endDate != null && !endDate.isEmpty())) {
            filter = "custom";
        }

        List<Laporan> toUpdate = new ArrayList<>();
        for (Laporan lap : laporanRepository.findAll()) {
            if (storeCode.equals(lap.getStoreCode())
                    && "Pending".equalsIgnoreCase(lap.getStatusApprove())
                    && isMatchDateFilter(lap.getTanggalInput(), filter, startDate, endDate)) {
                lap.setStatusApprove("Approved");
                lap.setRejectReason(null);
                toUpdate.add(lap);
            }
        }

        if (!toUpdate.isEmpty()) {
            laporanRepository.saveAll(toUpdate);
        }

        String redirectUrl = "redirect:/dashboard-am?filter=" + filter;
        if (startDate != null && !startDate.trim().isEmpty()) {
            redirectUrl += "&startDate=" + startDate.trim();
        }
        if (endDate != null && !endDate.trim().isEmpty()) {
            redirectUrl += "&endDate=" + endDate.trim();
        }
        return redirectUrl;
    }

    @PostMapping("/reject/{id}")
    public String rejectLaporan(@PathVariable("id") Long id,
                                @RequestParam("reason") String reason,
                                HttpSession session) {
        if (!"AM".equals(session.getAttribute("role"))) return "redirect:/";
        Laporan laporan = laporanRepository.findById(id).orElse(null);
        if (laporan != null) {
            laporan.setStatusApprove("Rejected");
            laporan.setRejectReason(reason != null ? reason.trim() : "-");
            laporanRepository.save(laporan);
        }
        return "redirect:/dashboard-am";
    }

    // HALAMAN FORM & SUMMARY TOKO
    @GetMapping("/form-laporan")
    public String showFormPage(HttpSession session, Model model) {
        if (session.getAttribute("storeCode") == null) return "redirect:/";
        model.addAttribute("storeCode", session.getAttribute("storeCode"));
        model.addAttribute("isDefaultPassword", Boolean.TRUE.equals(session.getAttribute("isDefaultPassword")));
        return "form-input";
    }

    @GetMapping("/summary-laporan")
    public String showSummaryPage(@RequestParam(value = "startDate", required = false) String startDate,
                                  @RequestParam(value = "endDate", required = false) String endDate,
                                  HttpSession session, Model model) {
        String storeCode = (String) session.getAttribute("storeCode");
        if (storeCode == null) return "redirect:/";

        List<Laporan> laporanToko = new ArrayList<>();
        for (Laporan l : laporanRepository.findAll()) {
            if (storeCode.equals(l.getStoreCode()) &&
                    isMatchDateFilter(l.getTanggalInput(), "semua", startDate, endDate)) {
                laporanToko.add(l);
            }
        }
        model.addAttribute("storeCode", storeCode);
        model.addAttribute("listLaporanToko", laporanToko);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        return "summary-laporan";
    }

    @GetMapping("/api/cek-plu")
    @ResponseBody
    public Map<String, Object> cekPluAPI(@RequestParam("plu") String plu, HttpSession session) {
        return excelReaderService.getDetailBarang((String) session.getAttribute("storeCode"), plu);
    }

    // ==========================================
    // SUBMIT LAPORAN - SIMPAN QTY & URL FOTO SUPABASE
    // ==========================================
    @PostMapping("/submit-laporan")
    public String submitLaporan(
            @RequestParam("foto") MultipartFile foto,
            @RequestParam("plu") String plu,
            @RequestParam("namaBarang") String namaBarang,
            @RequestParam(value = "qty", defaultValue = "1") Integer qty,
            @RequestParam(value = "expiredDate", required = false) String expiredDate,
            @RequestParam(value = "ldc", defaultValue = "0") String ldc,
            @RequestParam(value = "harga", defaultValue = "0") String harga,
            @RequestParam("keterangan") String keterangan,
            @RequestParam(value = "layakJual", required = false, defaultValue = "-") String layakJual,
            @RequestParam("jenisAjuan") String jenisAjuan,
            @RequestParam("namaPengaju") String namaPengaju,
            HttpSession session) {

        String storeCode = (String) session.getAttribute("storeCode");
        if (storeCode == null) return "redirect:/";

        try {
            String publicUrl = "";
            if (foto != null && !foto.isEmpty()) {
                publicUrl = supabaseStorageService.uploadFile(foto);
            }

            Map<String, Object> detailMaster = excelReaderService.getDetailBarang(storeCode, plu);

            String resolvedTitle = (detailMaster.get("title") != null && !detailMaster.get("title").toString().isEmpty())
                    ? detailMaster.get("title").toString()
                    : plu.trim();

            double hargaAngka = detailMaster.get("harga") instanceof Number
                    ? ((Number) detailMaster.get("harga")).doubleValue() : 0.0;
            double ldcAngka = detailMaster.get("ldc") instanceof Number
                    ? ((Number) detailMaster.get("ldc")).doubleValue() : 0.0;

            Laporan lap = new Laporan();
            lap.setStoreCode(storeCode);
            lap.setPlu(resolvedTitle);
            lap.setNamaBarang(namaBarang);
            lap.setQty((qty != null && qty > 0) ? qty : 1);
            lap.setExpiredDate(expiredDate);
            lap.setLdc(ldcAngka);
            lap.setHarga(hargaAngka);
            lap.setKeterangan(keterangan);
            lap.setLayakJual(layakJual);
            lap.setJenisAjuan(jenisAjuan);
            lap.setNamaPengaju(namaPengaju);
            lap.setFotoPath(publicUrl != null ? publicUrl : "");

            laporanRepository.save(lap);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return "redirect:/form-laporan";
    }
}
