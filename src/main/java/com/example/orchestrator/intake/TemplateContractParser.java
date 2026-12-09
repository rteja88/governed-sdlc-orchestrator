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
            "^(RUN_ID|SCENARIO|TARGET_SERVICE|REPO_PATH|REQUIREMENT_SUMMARY|POLICY_MAX_RETRIES|ALLOW_PROVISIONAL_DEFAULTS|HITL_GATES)\\s*:\\s*(.+)$",
            Pattern.CASE_INSENSITIVE
    );

    public RequirementContract parse(InputStream inputStream, String filename) throws IOException {
        String safeName = filename == null ? "template.txt" : filename.toLowerCase(Locale.ROOT);
        String text;

        if (safeName.endsWith(".pdf")) {
            byte[] bytes = inputStream.readAllBytes();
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

        Map<String, String> fields = new HashMap<>();
        for (String line : text.split("\\R")) {
            Matcher m = FIELD_LINE.matcher(line.trim());
            if (m.matches()) {
                fields.put(m.group(1).toUpperCase(Locale.ROOT), m.group(2).trim());
            }
        }

        Scenario scenario = Scenario.valueOf(
                fields.getOrDefault("SCENARIO", "GREENFIELD").toUpperCase(Locale.ROOT)
        );
        int maxRetries = Integer.parseInt(fields.getOrDefault("POLICY_MAX_RETRIES", "2"));
        boolean allowDefaults = Boolean.parseBoolean(
                fields.getOrDefault("ALLOW_PROVISIONAL_DEFAULTS", "false")
        );
        List<String> hitlGates = Arrays.stream(
                        fields.getOrDefault("HITL_GATES", "BREAKING_CHANGE_OR_SCHEMA,RELEASE_READINESS").split(",")
                )
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        return new RequirementContract(
                fields.getOrDefault("RUN_ID", "RUN-" + UUID.randomUUID().toString().substring(0, 8)),
                scenario,
                fields.getOrDefault("TARGET_SERVICE", "url-shortener"),
                fields.getOrDefault("REPO_PATH", "./workspace/url-shortener"),
                fields.getOrDefault("REQUIREMENT_SUMMARY", "Build Spring Boot URL shortener with APIs, analytics, and reliability."),
                maxRetries,
                allowDefaults,
                hitlGates
        );
    }
}
