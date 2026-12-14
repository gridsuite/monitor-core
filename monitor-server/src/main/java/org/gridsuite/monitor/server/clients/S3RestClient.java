/**
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package org.gridsuite.monitor.server.clients;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * @author Kevin Le Saulnier <kevin.le-saulnier at rte-france.com>
 */
public class S3RestClient {
    private static final Logger LOGGER = LoggerFactory.getLogger(S3RestClient.class);
    private static final int S3_DELETE_BATCH_SIZE = 1000;

    private final S3Client s3Client;

    private final String bucketName;

    public S3RestClient(S3Client s3Client, String bucketName) {
        this.s3Client = s3Client;
        this.bucketName = bucketName;
    }

    /**
     * We did not use downloadDirectory from s3 methods here because it downloads all files on device directly instead of letting us redirect the stream into zip stream
     */
    public byte[] downloadDirectoryAsZip(String directoryKey) throws IOException {
        List<String> filesKeys = getFilesKeysInDirectory(directoryKey);

        return buildZip(
            directoryKey,
            filesKeys,
            key -> s3Client.getObject(GetObjectRequest.builder()
                .bucket(bucketName)
                .key(key)
                .build())
        );
    }

    byte[] buildZip(String directoryKey, List<String> filesS3Keys, Function<String, InputStream> s3ObjectFetcher) throws IOException {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (ZipOutputStream zipOutputStream = new ZipOutputStream(outputStream)) {
            for (String fileS3Key : filesS3Keys) {
                if (fileS3Key.endsWith("/")) {
                    // s3 files with key endpoint with "/" are most of the time DIROBJ, empty s3 objects that simulate directory for users
                    // we ignore them here to prevent errors
                    continue;
                }
                String zipEntryName = fileS3Key.substring(directoryKey.length() + 1);
                zipOutputStream.putNextEntry(new ZipEntry(zipEntryName));
                try (InputStream in = s3ObjectFetcher.apply(fileS3Key)) {
                    in.transferTo(zipOutputStream);
                }
                zipOutputStream.closeEntry();
            }
        }

        return outputStream.toByteArray();
    }

    List<String> getFilesKeysInDirectory(String directoryKey) {
        List<String> filesS3Keys = new ArrayList<>();
        ListObjectsV2Request request = ListObjectsV2Request.builder()
            .bucket(bucketName)
            .prefix(directoryKey)
            .build();
        ListObjectsV2Response response;
        do {
            response = s3Client.listObjectsV2(request);
            response.contents().forEach(obj -> filesS3Keys.add(obj.key()));

            request = request.toBuilder()
                .continuationToken(response.nextContinuationToken())
                .build();
        } while (Boolean.TRUE.equals(response.isTruncated())); // S3 pagination, this loop ends if this is the last page

        return filesS3Keys;
    }

    public void deleteDirectory(String directoryKey) {
        List<ObjectIdentifier> objectsToDelete = getFilesKeysInDirectory(directoryKey)
                .stream()
                .map(key -> ObjectIdentifier.builder().key(key).build())
                .toList();

        if (!objectsToDelete.isEmpty()) {
            DeleteObjectsResponse response = s3Client.deleteObjects(DeleteObjectsRequest.builder()
                    .bucket(bucketName)
                    .delete(delete -> delete.objects(objectsToDelete))
                    .build());

            if (!response.errors().isEmpty()) {
                LOGGER.error("S3 partial deletion failure for directory '{}': {} object(s) could not be deleted: {}",
                        directoryKey, response.errors().size(), response.errors());
                throw S3Exception.builder().message("S3 deletion failed for " + response.errors().size() + " object(s) in directory: " + directoryKey).build();
            }
        }
    }

    public void deleteDirectories(List<String> directoryKeys) {
        List<ObjectIdentifier> objectsToDelete = directoryKeys.stream()
                .flatMap(directoryKey -> getFilesKeysInDirectory(directoryKey).stream())
                .map(key -> ObjectIdentifier.builder().key(key).build())
                .toList();

        int failures = 0;
        for (int i = 0; i < objectsToDelete.size(); i += S3_DELETE_BATCH_SIZE) {
            List<ObjectIdentifier> batch = objectsToDelete.subList(i, Math.min(i + S3_DELETE_BATCH_SIZE, objectsToDelete.size()));
            DeleteObjectsResponse response = s3Client.deleteObjects(DeleteObjectsRequest.builder()
                    .bucket(bucketName)
                    .delete(delete -> delete.objects(batch))
                    .build());
            if (!response.errors().isEmpty()) {
                LOGGER.error("S3 partial deletion failure: {} object(s) could not be deleted: {}", response.errors().size(), response.errors());
                failures += response.errors().size();
            }
        }
        if (failures > 0) {
            throw S3Exception.builder().message("S3 deletion failed for " + failures + " object(s) in directories: " + directoryKeys).build();
        }
    }
}
