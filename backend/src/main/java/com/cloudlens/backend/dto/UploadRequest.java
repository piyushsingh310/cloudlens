package com.cloudlens.backend.dto;

public class UploadRequest {
    private String fileName;
    private String fileType;
    private long fileSize;
    private String fileHeaderBase64;

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getFileType() {
        return fileType;
    }

    public void setFileType(String fileType) {
        this.fileType = fileType;
    }

    public long getFileSize() {
        return fileSize;
    }

    public void setFileSize(long fileSize) {
        this.fileSize = fileSize;
    }

    public String getFileHeaderBase64() {
        return fileHeaderBase64;
    }

    public void setFileHeaderBase64(String fileHeaderBase64) {
        this.fileHeaderBase64 = fileHeaderBase64;
    }
}
