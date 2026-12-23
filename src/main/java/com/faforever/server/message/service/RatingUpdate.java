package com.faforever.server.message.service;

import com.fasterxml.jackson.annotation.JsonProperty;

/// A changed rating published by faf-rating-service after it saved the rating, one per rated game, player and
/// leaderboard. Only the fields this service uses are mapped.
public record RatingUpdate(
        int gameId,
        int playerId,
        @JsonProperty("rating_type")
        String leaderboard,
        double newRatingMean,
        double newRatingDeviation
) {}
