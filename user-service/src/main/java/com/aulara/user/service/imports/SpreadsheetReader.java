package com.aulara.user.service.imports;

import com.aulara.common.exception.BadRequestException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns an uploaded {@code .xlsx} or {@code .csv} into a canonical header list plus one string-keyed map
 * per data row — or throws a {@link BadRequestException} (HTTP 400) for anything empty, oversized,
 * over-long, or malformed. It never returns a 500 and never trusts the file's shape.
 *
 * <p><b>Malicious-file hardening</b>, all applied before any domain logic: a 5 MB byte cap, a 2000
 * data-row cap, a 32-column cap, and POI's zip-bomb inflate-ratio guard. Header names are canonicalized
 * (lower-cased, spaces/underscores/hyphens stripped) so {@code "Subject Area"}, {@code subject_area} and
 * {@code subjectarea} all resolve to one field. Cell values are read as their displayed text (no formula
 * evaluation) and trimmed.
 */
@Component
public class SpreadsheetReader {

    static final int MAX_BYTES = 5 * 1024 * 1024; // 5 MB
    static final int MAX_ROWS = 2000;             // data rows, header excluded
    static final int MAX_COLUMNS = 32;

    /** A parsed sheet: canonical header names and the data rows (1-based file row numbers preserved). */
    public record ParsedSheet(List<String> headers, List<ParsedRow> rows) {
    }

    public record ParsedRow(int rowNumber, Map<String, String> values) {
    }

    public ParsedSheet read(String filename, byte[] content) {
        if (content == null || content.length == 0) {
            throw new BadRequestException("The uploaded file is empty");
        }
        if (content.length > MAX_BYTES) {
            throw new BadRequestException("The file is too large (maximum 5 MB)");
        }
        String lower = filename == null ? "" : filename.toLowerCase();
        if (lower.endsWith(".xlsx")) {
            return readXlsx(content);
        }
        if (lower.endsWith(".csv")) {
            return readCsv(content);
        }
        throw new BadRequestException("Unsupported file type; upload a .xlsx or .csv file");
    }

    private ParsedSheet readXlsx(byte[] content) {
        // Reject any archive entry that inflates more than 100x (a zip bomb) rather than exhausting memory.
        ZipSecureFile.setMinInflateRatio(0.01d);
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new BadRequestException("The workbook contains no sheets");
            }
            org.apache.poi.ss.usermodel.Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter();

            int firstRow = sheet.getFirstRowNum();
            Row headerRow = sheet.getRow(firstRow);
            if (headerRow == null) {
                throw new BadRequestException("The file has no header row");
            }
            List<String> headers = new ArrayList<>();
            int columns = Math.min(Math.max(headerRow.getLastCellNum(), 0), MAX_COLUMNS);
            for (int c = 0; c < columns; c++) {
                headers.add(canonical(formatter.formatCellValue(headerRow.getCell(c))));
            }

            List<ParsedRow> rows = new ArrayList<>();
            for (int r = firstRow + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                Map<String, String> values = readRow(headers, formatter, row);
                if (values.values().stream().allMatch(String::isBlank)) {
                    continue; // wholly blank line
                }
                if (rows.size() >= MAX_ROWS) {
                    throw new BadRequestException("Too many rows (maximum " + MAX_ROWS + ")");
                }
                rows.add(new ParsedRow(r + 1, values)); // +1: POI is 0-based, file rows are 1-based
            }
            return new ParsedSheet(headers, rows);
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("The Excel file could not be read; ensure it is a valid .xlsx");
        }
    }

    private Map<String, String> readRow(List<String> headers, DataFormatter formatter, Row row) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int c = 0; c < headers.size(); c++) {
            String key = headers.get(c);
            if (key.isBlank()) {
                continue;
            }
            values.put(key, formatter.formatCellValue(row.getCell(c)).trim());
        }
        return values;
    }

    private ParsedSheet readCsv(byte[] content) {
        String text = new String(content, StandardCharsets.UTF_8);
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                .setTrim(true)
                .build();
        try (CSVParser parser = CSVParser.parse(text, format)) {
            List<String> headers = parser.getHeaderNames().stream()
                    .limit(MAX_COLUMNS).map(this::canonical).toList();
            if (headers.isEmpty()) {
                throw new BadRequestException("The file has no header row");
            }
            List<ParsedRow> rows = new ArrayList<>();
            int fileRow = 1; // the header occupies line 1
            for (CSVRecord record : parser) {
                fileRow++;
                Map<String, String> values = new LinkedHashMap<>();
                for (int c = 0; c < headers.size(); c++) {
                    String key = headers.get(c);
                    if (key.isBlank()) {
                        continue;
                    }
                    String value = c < record.size() ? record.get(c) : "";
                    values.put(key, value == null ? "" : value.trim());
                }
                if (values.values().stream().allMatch(String::isBlank)) {
                    continue;
                }
                if (rows.size() >= MAX_ROWS) {
                    throw new BadRequestException("Too many rows (maximum " + MAX_ROWS + ")");
                }
                rows.add(new ParsedRow(fileRow, values));
            }
            return new ParsedSheet(headers, rows);
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("The CSV file could not be read; ensure it is valid CSV");
        }
    }

    /** Lower-case, strip surrounding whitespace, and remove spaces/underscores/hyphens for matching. */
    private String canonical(String header) {
        return header == null ? "" : header.trim().toLowerCase().replaceAll("[\\s_-]", "");
    }
}
