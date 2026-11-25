package com.aulara.user.dto.response;

/** Row tallies for an import preview/result: how many parsed, and how they broke down. */
public record ImportCounts(int total, int valid, int invalid, int duplicate) {
}
