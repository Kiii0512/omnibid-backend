package com.omnibid.service.admin;

import com.omnibid.security.CurrentUser;

import java.time.LocalDate;

public interface AdminExportService {

    record CsvExportResult(
            String filename,
            byte[] content,
            int rowCount,
            boolean truncated
    ) {}

    CsvExportResult exportCsv(
            CurrentUser admin,
            String resource,
            LocalDate from,
            LocalDate to,
            String status,
            String keyword
    );
}
