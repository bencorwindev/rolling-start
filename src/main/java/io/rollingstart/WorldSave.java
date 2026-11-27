package io.rollingstart;

import java.util.List;

// The saved form of a World: stored facts only, every collection in ID order.
// Kept apart from the model classes so refactoring them never breaks old saves.
// Anything World can calculate (lookups, career stats, driver ACTIVE/FREE_AGENT
// status) is left out and rebuilt on load. Optional values are null when absent.
// Change FORMAT whenever this shape changes, and convert older saves on load.
record WorldSave(
        int format,
        int firstYear,
        Rules rules,
        int offseasonStep,                      // 0 outside an offseason
        List<CalendarSave> upcomingCalendars,   // null until set
        List<PlannedTeam> newTeamPlan,          // step 4 only: null until rolled, then the teams still to found
        List<OrganizationFinances> finances,
        List<PyramidSave> pyramids,
        List<ScoringSystemSave> scoringSystems,
        List<SeriesSave> series,
        List<TrackSave> tracks,
        List<OrganizationSave> organizations,
        List<TeamSave> teams,
        List<DriverSave> drivers,
        List<SeatContractSave> seatContracts,
        List<AcademyContractSave> academyContracts,
        List<AbsenceSave> absences,
        List<LineupSave> lineups,
        List<RaceResultSave> raceResults,
        List<SeasonSave> seasons,
        List<CarNumberSave> carNumbers) {

    static final int FORMAT = 3;   // 2: car numbers, driver codes, abbreviations, new rule groups; 3: subsidized salaries are full pay (see SaveUpgrades)

    record PyramidSave(long id, String name, double prestige, RaceLength.Kind raceLengthKind, int raceLengthValue, String abbreviation){}

    record ScoringSystemSave(long id, String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff){}

    record SeriesSave(long id, String name, long pyramidId, int tier, int carsPerTeam, int minTeams, int maxTeams, long scoringSystemId, String abbreviation){}

    record TrackSave(long id, String name, Nationality country, TrackType trackType, int lengthMetres){}

    record OrganizationSave(long id, String name, OrganizationStatus status, int foundedSeason, int inactiveSeason,
                            ManagementStyle managementStyle, long balance, int lastStyleChangeSeason){}

    record TeamSave(long id, String name, long seriesId, long organizationId, TeamStatus status, Nationality nationality,
                    int firstSeason, int foldedSeason, double rating, double ovalAdjustment, double streetAdjustment){}

    record DriverSave(long id, String name, int yearOfBirth, Nationality nationality, Gender gender, double rating, int debutSeason,
                      Integer retiredSeason, double ovalAdjustment, double streetAdjustment, boolean prodigy, String code){}

    record SeatContractSave(long id, long driverId, long teamId, ContractType type, int startSeason, int startRound, int endSeason,
                            List<Long> salaries, boolean payDriver, boolean releaseClause, Long subsidyOrganizationId, List<Long> subsidyAmounts,
                            Integer terminatedSeason, Integer terminatedLastRound, ContractEndReason endReason){}

    record AcademyContractSave(long id, long driverId, long organizationId, int joinedSeason, Integer exitSeason, AcademyExitReason exitReason){}

    record AbsenceSave(long id, long driverId, Long teamId, int startSeason, int startRound, int endSeason, int endRound, AbsenceReason reason){}

    // null seats are empty
    record LineupSave(long id, int season, int round, long teamId, List<Long> seats){}

    record RaceEntrySave(long driverId, long teamId, double driverRating, double driverTrackAdjustment, double teamRating, double teamTrackAdjustment,
                         int qualifyingRoll, double qualifyingScore, Integer gridPosition, Integer raceRoll, Double gridBonusPercent, Double raceScore,
                         Integer lapsCompleted, Long raceTimeMillis, FinishStatus status, Integer position, int points, boolean pole, boolean fastestLap){}

    record RaceResultSave(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<RaceEntrySave> entries){}

    record CalendarSave(long seriesId, List<Long> trackIds){}

    record CarNumberSave(long id, int season, long seriesId, long driverId, int number){}

    record DriverRatingSave(long driverId, double rating){}

    record TeamRatingSave(long teamId, double rating, double ovalAdjustment, double streetAdjustment){}

    record StandingsSave(long seriesId, List<Standing> drivers, List<Standing> teams){}

    // finalStandings is null until the season closes
    record SeasonSave(long id, int year, List<CalendarSave> calendars, List<DriverRatingSave> driverRatings,
                      List<TeamRatingSave> teamRatings, List<StandingsSave> finalStandings){}
}
