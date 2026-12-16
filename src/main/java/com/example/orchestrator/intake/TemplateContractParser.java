package com.example.orchestrator.intake;

import com.example.orchestrator.model.ContractAndState.RequirementContract;
import com.example.orchestrator.model.ContractAndState.Scenario;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class TemplateContractParser {

    private static final Pattern FIELD_LINE = Pattern.compile(
            "^(SCENARIO|TARGET_SERVICE|REPO_PATH|REQUIREMENT_SUMMARY|POLICY_MAX_RETRIES|ALLOW_PROVISIONAL_DEFAULTS|HITL_GATES)\\s*:\\s*(.+)$",
            Pattern.CASE_INSENSITIVE
    );

    public record ParseResult(RequirementContract contract, List<String> warnings) {}

    public RequirementContract parse(InputStream inputStream, String filename) throws IOException {
        return parseWithValidation(inputStream, filename).contract();
    }

    public ParseResult parseWithValidation(InputStream inputStream, String filename) throws IOException {
        String safeName = filename == null ? "template.txt" : filename.toLowerCase(Locale.ROOT);
        if (!safeName.endsWith(".pdf") && !safeName.endsWith(".docx") && !safeName.endsWith(".txt")) {
            throw new IllegalArgumentException("Unsupported file type. Upload a DOCX, PDF, or TXT file.");
        }
        String text;

        if (safeName.endsWith(".pdf")) {
            byte[] bytes = inputStream.readAllBytes();
            if (bytes.length == 0) {
                throw new IllegalArgumentException("The uploaded file is empty.");
            }
            try (PDDocument doc = Loader.loadPDF(bytes)) {
                text = new PDFTextStripper().getText(doc);
            }
        } else if (safeName.endsWith(".docx")) {
            try (XWPFDocument docx = new XWPFDocument(inputStream)) {
                StringBuilder sb = new StringBuilder();
                for (XWPFParagraph p : docx.getParagraphs()) {
                    sb.append(p.getText()).append("\n");
                }
                docx.getTables().forEach(table -> table.getRows().forEach(row -> {
                    if (row.getTableCells().size() >= 2) {
                        sb.append(row.getCell(0).getText().trim())
                          .append(": ")
                          .append(row.getCell(1).getText().trim())
                          .append("\n");
                    }
                }));
                text = sb.toString();
            }
        } else {
            text = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (text.isBlank()) {
            throw new IllegalArgumentException("No readable text was found. Scanned PDFs need OCR before upload.");
        }

        Map<String, String> fields = new HashMap<>();
        for (String line : text.split("\\R")) {
            Matcher m = FIELD_LINE.matcher(line.trim());
            if (m.matches()) {
                String value = m.group(2).trim();
                if (!value.isEmpty()) {
                    fields.put(m.group(1).toUpperCase(Locale.ROOT), value);
                }
            }
        }

        List<String> warnings = new ArrayList<>();
        for (String required : List.of("SCENARIO", "TARGET_SERVICE", "REPO_PATH", "REQUIREMENT_SUMMARY")) {
            if (!fields.containsKey(required)) {
                warnings.add(required + " is missing; a default will be used. Review the parsed requirement before starting.");
            }
        }

        Scenario scenario;
        try {
            scenario = Scenario.valueOf(fields.getOrDefault("SCENARIO", "GREENFIELD").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("SCENARIO must be GREENFIELD, BROWNFIELD, or AMBIGUOUS.");
        }
        int maxRetries;
        try {
            maxRetries = Integer.parseInt(fields.getOrDefault("POLICY_MAX_RETRIES", "2"));
            if (maxRetries < 0) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("POLICY_MAX_RETRIES must be a non-negative whole number.");
        }
        boolean allowDefaults = Boolean.parseBoolean(
                fields.getOrDefault("ALLOW_PROVISIONAL_DEFAULTS", "false")
        );
        if (fields.containsKey("ALLOW_PROVISIONAL_DEFAULTS")
                && !Set.of("true", "false").contains(fields.get("ALLOW_PROVISIONAL_DEFAULTS").toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("ALLOW_PROVISIONAL_DEFAULTS must be true or false.");
        }
        List<String> hitlGates = Arrays.stream(
                        fields.getOrDefault("HITL_GATES", "BREAKING_CHANGE_OR_SCHEMA,RELEASE_READINESS").split(",")
                )
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        RequirementContract contract = new RequirementContract(
                scenario,
                fields.getOrDefault("TARGET_SERVICE", "url-shortener"),
                fields.getOrDefault("REPO_PATH", "./workspace/url-shortener"),
                fields.getOrDefault("REQUIREMENT_SUMMARY", "Build Spring Boot URL shortener with APIs, analytics, and reliability."),
                maxRetries,
                allowDefaults,
                hitlGates
        );
        return new ParseResult(contract, List.copyOf(warnings));
    }
}
