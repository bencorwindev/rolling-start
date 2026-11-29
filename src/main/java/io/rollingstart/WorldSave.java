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
        List<RaceLengthSave> upcomingRaceLengths,   // races with their own length in those calendars (null when none set)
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
        List<CarNumberSave> carNumbers,
        List<GuestEntrySave> guestEntries) {   // null before 1.2

    static final int FORMAT = 8;   // 2: car numbers, driver codes, abbreviations, new rule groups; 3: subsidized salaries are full pay;
                                   // 4: race lengths per series, earlier names; 5: per-race lengths, new rule values;
                                   // 6: 1.1 market and academy values; 7: 1.2 weekends, guests; 8: expansion per open place (see SaveUpgrades)

    // earlierNames: oldest first, each with the last season it was used (never null after loading)
    record PyramidSave(long id, String name, double prestige, String abbreviation, List<EarlierName> earlierNames){}

    // stagePoints: null in saves from before stages (none)
    record ScoringSystemSave(long id, String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff, List<Integer> stagePoints){}

    record SeriesSave(long id, String name, long pyramidId, int tier, int carsPerTeam, int minTeams, int maxTeams, long scoringSystemId, String abbreviation,
                      RaceLength.Kind raceLengthKind, int raceLengthValue, List<EarlierName> earlierNames, int stages,
                      PlayoffFormat playoffs, Long hostSeriesId, String className, double paceOffset, int driversPerCar){}   // driversPerCar 0 (missing) reads as 1
                      // stages 0 (missing) reads as 1; playoffs null for none; hostSeriesId null unless a class; className null without classes

    record TrackSave(long id, String name, Nationality country, TrackType trackType, int lengthMetres){}

    record OrganizationSave(long id, String name, OrganizationStatus status, int foundedSeason, int inactiveSeason,
                            ManagementStyle managementStyle, long balance, int lastStyleChangeSeason, List<EarlierName> earlierNames){}

    record TeamSave(long id, String name, long seriesId, long organizationId, TeamStatus status, Nationality nationality,
                    int firstSeason, int foldedSeason, double rating, double ovalAdjustment, double streetAdjustment, List<EarlierName> earlierNames){}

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
                         Integer lapsCompleted, Long raceTimeMillis, FinishStatus status, Integer position, int points, boolean pole, boolean fastestLap,
                         List<Integer> stageRolls, List<Integer> stagePositions, int stagePoints, int car){}   // stage lists null before stages; car 0 unless shared

    record RaceResultSave(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<RaceEntrySave> entries,
                          List<Integer> stageEndLaps){}   // null before stages

    record CalendarSave(long seriesId, List<Long> trackIds, List<Integer> weekends, List<Integer> openToGuests){   // weekends null: 1, 2, 3...; openToGuests: weekends
        CalendarSave(long seriesId, List<Long> trackIds){
            this(seriesId, trackIds, null, null);
        }
    }

    record GuestEntrySave(long id, int season, int round, long seriesId, long teamId, long driverId){}

    // A race with its own length: a series' round, in laps, metres or minutes
    record RaceLengthSave(long seriesId, int round, RaceLength.Kind kind, int value){}

    record CarNumberSave(long id, int season, long seriesId, long driverId, int number){}

    record DriverRatingSave(long driverId, double rating){}

    record TeamRatingSave(long teamId, double rating, double ovalAdjustment, double streetAdjustment){}

    record StandingsSave(long seriesId, List<Standing> drivers, List<Standing> teams, boolean playoffs, boolean sharedChampions){}
    // playoffs: driver table in playoff order; sharedChampions: everyone level with the leader is a champion

    record PlayoffSave(long seriesId, PlayoffFormat format){}

    // finalStandings is null until the season closes
    record SeasonSave(long id, int year, List<CalendarSave> calendars, List<DriverRatingSave> driverRatings,
                      List<TeamRatingSave> teamRatings, List<StandingsSave> finalStandings, List<RaceLengthSave> raceLengths,
                      List<PlayoffSave> playoffs){}   // null before playoffs existed
}
