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
        List<GuestEntrySave> guestEntries,     // null before 1.2
        List<RaceNameSave> raceNames,          // null before 1.3
        List<PowertrainSave> powertrains,      // null before 2.0
        EngineersSave engineers,               // null before 2.0
        OwnersSave owners,                     // null before 2.0
        PlayerSave player,                     // null outside Organization mode (2.0)
        List<OfferRefusal> offerRefusals,      // null when there are none (2.0)
        DriverMarket driverMarket,             // null unless the player is in the middle of one (2.0)
        List<Buyout> buyouts,                  // null when there are none (2.0)
        DevelopmentBook.Save development,     // null outside Organization mode (2.0)
        VoteBook.Save votes,                  // null outside Organization mode and in early 2.0 test careers
        List<TeamSale> teamSales,             // null when there are none (2.1)
        String setupCalendarDraft,            // 2.1: setup only, the calendar editor's draft as JSON; null when none
        List<PastOffer> pastOffers) {         // 2.1: null when there are none

    record PlayerSave(long ownerId, ManagementStyle style, boolean readyMade, boolean retired, StartingMoney startingMoney,
                      List<StaffArea> areas, java.util.Map<Long, List<Long>> standIns, List<Long> resting, List<Long> academyTargets,
                      java.util.Map<Long, List<Long>> reserveTargets, List<Long> engineersRefused,
                      SaleOffer saleOffer, List<Long> earlierOwners, List<Long> academyAsked){}   // null in early 2.0 test careers

    record OwnersSave(List<OwnerSave> owners, List<Ownership> ownerships, List<OwnerTransfer> transfers){}
    record OwnerSave(long id, String name, int yearOfBirth, Nationality nationality, Gender gender, Long driverId, Long parentId, long fortune){}

    record EngineersSave(List<EngineerSave> engineers, List<EngineerContract> contracts, List<EngineerSeat> seats){}
    record EngineerSave(long id, String name, int yearOfBirth, Nationality nationality, Gender gender, Long driverId, int firstSeason, double strategy, double reactions, Integer lastSeason){}

    static final int FORMAT = 19;   // 2: car numbers, driver codes, abbreviations, new rule groups; 3: subsidized salaries are full pay;
                                   // 4: race lengths per series, earlier names; 5: per-race lengths, new rule values;
                                   // 6: 1.1 market and academy values; 7: 1.2 weekends, guests; 8: expansion per open place;
                                   // 9: running costs, balances capped; 10: tier income 1.6; 11: drops scaled to calendar length;
                                   // 12: career pathways, more re-signing (see SaveUpgrades); 13: kart and motorbike disciplines;
                                   // 14: race entries saved as rows (RaceEntryRows; older entries still read as objects);
                                   // 15: running costs stop growing past runningCostMaxCars (from the defaults);
                                   // 16: race pace over luck (roll base, team drift, car strength in the market; see SaveUpgrades);
                                   // 17: track layouts (a track's mainTrackId and layoutName; older saves have none);
                                   // 18: car parts, powertrains, tyres, pit stops, engineers and owners (2.0);
                                   // 19: women-only series and teams sold between organizations (2.1)

    // earlierNames: oldest first, each with the last season it was used (never null after loading)
    record PyramidSave(long id, String name, double prestige, String abbreviation, List<EarlierName> earlierNames){}

    // stagePoints: null in saves from before stages (none)
    record ScoringSystemSave(long id, String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff, List<Integer> stagePoints,
                             List<Integer> qualifyingPoints, Integer ledLapBonus, Integer mostLapsLedBonus){}   // 2.1, format 19: null for none

    record SeriesSave(long id, String name, long pyramidId, int tier, int carsPerTeam, int minTeams, int maxTeams, long scoringSystemId, String abbreviation,
                      RaceLength.Kind raceLengthKind, int raceLengthValue, List<EarlierName> earlierNames, int stages,
                      PlayoffFormat playoffs, Long hostSeriesId, String className, double paceOffset, int driversPerCar,
                      Double specShare, Discipline discipline, Boolean electric, TyreSupply tyres, Boolean safetyCars, Boolean womenOnly, Boolean specLocked){   // womenOnly and specLocked null unless they are (2.1); tyres null without pit stops (2.0); safetyCars false when off, else null (2.0); electric null unless it is (2.0); driversPerCar 0 (missing) reads as 1; specShare null unless a spec series (1.3); discipline null for cars (1.3)
        SeriesSave(long id, String name, long pyramidId, int tier, int carsPerTeam, int minTeams, int maxTeams, long scoringSystemId, String abbreviation,
                   RaceLength.Kind raceLengthKind, int raceLengthValue, List<EarlierName> earlierNames, int stages,
                   PlayoffFormat playoffs, Long hostSeriesId, String className, double paceOffset, int driversPerCar, Double specShare){
            this(id, name, pyramidId, tier, carsPerTeam, minTeams, maxTeams, scoringSystemId, abbreviation, raceLengthKind, raceLengthValue, earlierNames, stages,
                playoffs, hostSeriesId, className, paceOffset, driversPerCar, specShare, null, null, null, null, null, null);
        }
    }
                      // stages 0 (missing) reads as 1; playoffs null for none; hostSeriesId null unless a class; className null without classes

    record TrackSave(long id, String name, Nationality country, TrackType trackType, int lengthMetres,
                     List<EarlierName> earlierNames, List<Track.EarlierLayout> earlierLayouts, Discipline discipline,
                     Long mainTrackId, String layoutName, Double rainChance){   // rainChance null for its country's (2.0)
                       // mainTrackId null unless a layout, layoutName null unless named (1.4); both lists null when unchanged (and before 1.3); discipline null for circuits (1.3)
        TrackSave(long id, String name, Nationality country, TrackType trackType, int lengthMetres){
            this(id, name, country, trackType, lengthMetres, null, null, null, null, null, null);
        }
    }

    record OrganizationSave(long id, String name, OrganizationStatus status, int foundedSeason, int inactiveSeason,
                            ManagementStyle managementStyle, long balance, int lastStyleChangeSeason, List<EarlierName> earlierNames){}

    record TeamSave(long id, String name, long seriesId, long organizationId, TeamStatus status, Nationality nationality,
                    int firstSeason, int foldedSeason, double rating, double ovalAdjustment, double streetAdjustment, List<EarlierName> earlierNames,
                    Boolean shutDown, Double aerodynamics, Double chassis, Double reliability, Long powertrainId, Double pitCrew, Double facilities,
                    List<EarlierNationality> earlierNationalities){}   // parts null before 2.0; shutDown: null before 1.3 (every earlier fold was over money); earlierNationalities: 2.1, null when never changed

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
                         List<Integer> stageRolls, List<Integer> stagePositions, int stagePoints, int car,
                         List<Integer> stints, List<Integer> restartRolls, Integer lapsLed){}   // lapsLed: 2.1 (format 19), null before   // stints: tyre, laps, roll and stop for each in turn, null without pit stops (2.0);   // stage lists null before stages; car 0 unless shared

    record RaceResultSave(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<RaceEntrySave> entries,
                          List<Integer> stageEndLaps, RaceConditions conditions,   // null before stages; null for a dry race without safety cars (2.0)
                          Boolean sprint, Integer reversedGrid){                    // 2.1: null for a race that isn't a sprint
        RaceResultSave(long id, int season, int round, long seriesId, long trackId, long scoringSystemId, int totalLaps, List<RaceEntrySave> entries,
                       List<Integer> stageEndLaps, RaceConditions conditions){
            this(id, season, round, seriesId, trackId, scoringSystemId, totalLaps, entries, stageEndLaps, conditions, null, null);
        }
    }

    // weekends: each race's round (null: 1, 2, 3...); openToGuests: rounds; weeks: each race's week
    // (null before 1.3 and whenever they're the same as the rounds)
    // specShare: a played season's spec series and its team share; null otherwise (and before 1.3)
    // formats (2.1): sprints and races with their own scoring, null when none
    record CalendarSave(long seriesId, List<Long> trackIds, List<Integer> weekends, List<Integer> openToGuests, List<Integer> weeks, Double specShare, TyreSupply tyres,   // tyres: a played season's, null without pit stops
                        List<RaceFormatSave> formats){
        CalendarSave(long seriesId, List<Long> trackIds, List<Integer> weekends, List<Integer> openToGuests, List<Integer> weeks, Double specShare, TyreSupply tyres){
            this(seriesId, trackIds, weekends, openToGuests, weeks, specShare, tyres, null);
        }
        CalendarSave(long seriesId, List<Long> trackIds){
            this(seriesId, trackIds, null, null, null, null, null);
        }
        CalendarSave(long seriesId, List<Long> trackIds, List<Integer> weekends, List<Integer> openToGuests){
            this(seriesId, trackIds, weekends, openToGuests, null, null, null);
        }
        CalendarSave(long seriesId, List<Long> trackIds, List<Integer> weekends, List<Integer> openToGuests, List<Integer> weeks){
            this(seriesId, trackIds, weekends, openToGuests, weeks, null, null);
        }
    }

    // 2.1: a race's round, whether it's a sprint (null: no), how much of its grid is reversed and its own scoring system (null: none)
    record RaceFormatSave(int round, Boolean sprint, Integer reversedGrid, Long scoringSystemId){}

    record GuestEntrySave(long id, int season, int round, long seriesId, long teamId, long driverId){}
    // A race's own name (season, series and weekend); races without one are called after their track
    record RaceNameSave(int season, long seriesId, int weekend, String name){}

    // A race with its own length: a series' round, in laps, metres or minutes
    record RaceLengthSave(long seriesId, int round, RaceLength.Kind kind, int value){}

    record CarNumberSave(long id, int season, long seriesId, long driverId, int number){}

    // organizationId null for the independent supplier; lastSeason null while it's made
    record PowertrainSave(long id, long seriesId, Long organizationId, boolean electric, int firstSeason, Integer lastSeason, double performance, double reliability){}

    record DriverRatingSave(long driverId, double rating){}

    record TeamRatingSave(long teamId, double rating, double ovalAdjustment, double streetAdjustment, Double breakdownFactor, Long powertrainId, Double tyreWear, Double pitCrew){}   // the last four null before 2.0

    record StandingsSave(long seriesId, List<Standing> drivers, List<Standing> teams, boolean playoffs, boolean sharedChampions){}
    // playoffs: driver table in playoff order; sharedChampions: everyone level with the leader is a champion

    record PlayoffSave(long seriesId, PlayoffFormat format){}

    // finalStandings is null until the season closes
    record SeasonSave(long id, int year, List<CalendarSave> calendars, List<DriverRatingSave> driverRatings,
                      List<TeamRatingSave> teamRatings, List<StandingsSave> finalStandings, List<RaceLengthSave> raceLengths,
                      List<PlayoffSave> playoffs){}   // null before playoffs existed
}
