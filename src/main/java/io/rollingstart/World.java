package io.rollingstart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.Predicate;

// Owns every object in the universe and is the only way to create or change
// them. Each kind lives in a LinkedHashMap keyed by an ID that World assigns from
// the map's size; nothing is ever removed.
//
// Model constructors and change methods are package-private, so engines (in
// their own package) must come through here, where every rule that spans
// objects or depends on Rules is checked, along with when each action may
// happen:
//   SETUP      before the first season: build the universe
//   IN_SEASON  rounds run one at a time: absences and call-ups, the round's lineups, results, mid-season signings
//   OFFSEASON  after closeSeason, in 12 steps taken in order with advanceOffseason():
//      1 close (income)        5 calendars             9 academy recruitment
//      2 rating changes        6 contract endings     10 race seat market
//      3 retirements           7 re-signing           11 reserve market
//      4 universe changes      8 rookies              12 graduations, then startSeason
//     Each offseason action is refused outside its step. Setup has no steps.
//
// "Season" in every model is the year.
public class World {
    public enum Phase { SETUP, IN_SEASON, OFFSEASON }

    private final Rules rules;
    private final int firstYear;

    private final Map<Long, Pyramid> pyramids = new LinkedHashMap<>();
    private final Map<Long, ScoringSystem> scoringSystems = new LinkedHashMap<>();
    private final Map<Long, Series> series = new LinkedHashMap<>();
    private final Map<Long, Track> tracks = new LinkedHashMap<>();
    private final Map<Long, Organization> organizations = new LinkedHashMap<>();
    private final Map<Long, Team> teams = new LinkedHashMap<>();
    private final Map<Long, Driver> drivers = new LinkedHashMap<>();
    private final Map<Long, SeatContract> seatContracts = new LinkedHashMap<>();
    private final Map<Long, AcademyContract> academyContracts = new LinkedHashMap<>();
    private final Map<Long, Absence> absences = new LinkedHashMap<>();
    // Lookup indexes over the three above (nothing is ever removed from them), oldest first
    private final Map<Long, List<SeatContract>> contractsByDriver = new HashMap<>();
    private final Map<Long, List<SeatContract>> contractsByTeam = new HashMap<>();
    private final Map<Long, List<AcademyContract>> academyByDriver = new HashMap<>();
    private final Map<Long, List<AcademyContract>> academyByOrganization = new HashMap<>();
    private final Map<Long, List<Absence>> absencesByDriver = new HashMap<>();
    private final Map<Long, Lineup> lineups = new LinkedHashMap<>();
    private final Map<Long, RaceResult> raceResults = new LinkedHashMap<>();
    private final Map<Long, Season> seasons = new LinkedHashMap<>();
    private final Map<Long, OrganizationFinances> finances = new LinkedHashMap<>();
    private final Map<Long, CarNumber> carNumbers = new LinkedHashMap<>();
    private final Map<Long, GuestEntry> guestEntries = new LinkedHashMap<>();
    private final Map<Long, Powertrain> powertrains = new LinkedHashMap<>();
    private final Engineers engineers = new Engineers(this);

    public Engineers engineers(){
        return engineers;
    }
    private final DevelopmentBook development = new DevelopmentBook(this);

    public DevelopmentBook development(){
        return development;
    }
    // Organization mode, once everyone is signed (offseason step 12)
    private final VoteBook votes = new VoteBook(this);

    public VoteBook votes(){
        return votes;
    }
    // Votes are held, and what passes is changed, in step 4 before new teams are planned
    void requireVotes(String action){
        requirePlayer();
        requireStep(4, action);
        requireBeforePlan(action);
    }
    // Between seasons as before (step 2), in Organization mode's spending, or a car shake-up voted in
    private void requireCarChange(String action){
        if(offseasonStep() != 4 || !votes.isOpened())
            requireStepOrDevelopment(2, action);
        else
            requireVotes(action);
    }

    // With the calendars, or voted in
    private void requireScoring(String action){
        if(offseasonStep() != 4 || !votes.isOpened())
            requireSetupOrStep(5, action);
        else
            requireVotes(action);
    }

    void requireDevelopment(String action){
        requirePlayer();
        requireStep(12, action);
    }
    // In its own step of an offseason, or as organizations develop their cars
    private void requireStepOrDevelopment(int step, String action){
        if(player == null || phase() != Phase.OFFSEASON || offseasonStep != 12)
            requireStep(step, action);
    }
    private void requireSupplierChoice(String action){
        if(player == null || phase() != Phase.OFFSEASON || offseasonStep != 12)
            requireSetupOrStep(4, action);
    }
    // An engineer who turned the player down this offseason won't be asked again
    public void engineerRefused(long engineerId){
        requireStep(11, "Hiring an engineer");
        engineers.engineer(engineerId);
        requirePlayer().engineerRefused(engineerId);
    }
    public void engineersDone(){
        if(player != null)
            player.engineersDone();
    }

    private final Owners owners = new Owners(this);

    public Owners owners(){
        return owners;
    }
    // Owners act in step 3, before cuts; the player also at step 4's pause, before new teams are planned
    void requireOwnerMarket(String action){
        if(phase() != Phase.OFFSEASON || offseasonStep != 4)
            requireStep(3, action);
        requireBeforePlan(action);
    }

    // ---------------------------------------------------------------- Organization mode (2.0)

    private Player player;   // null in the commissioner's game

    public Optional<Player> player(){
        return Optional.ofNullable(player);
    }

    // Turns this career into Organization mode, for good: the player is a new owner who
    // doesn't have an organization yet
    public Player startPlayer(String name, int age, Nationality nationality, Gender gender, long fortune, ManagementStyle style, boolean readyMade){
        if(player != null)
            throw new IllegalStateException("This career is already in Organization mode");
        if(style == null)
            throw new IllegalArgumentException("Choose a management style");
        Owner owner = owners.add(name, signingYear() - age, nationality, gender, null, fortune);
        player = new Player(owner.getId(), style, readyMade, false, null);
        player.run(StaffArea.VOTES, true);
        return player;
    }

    // For a universe still being built: what teams cost isn't known yet, so the money comes
    // when the player founds their organization
    public Player startBuildingPlayer(String name, int age, Nationality nationality, Gender gender, StartingMoney money, ManagementStyle style){
        requireSetup("Building as an owner");
        requireNoDrivers();
        if(money == null)
            throw new IllegalArgumentException("Choose your starting money");
        Player started = startPlayer(name, age, nationality, gender, 0, style, false);
        player = new Player(started.getOwnerId(), style, false, false, money);
        player.run(StaffArea.VOTES, true);
        return player;
    }

    public void settleStartingMoney(long fortune){
        if(requirePlayer().getStartingMoney().isEmpty())
            throw new IllegalStateException("You already have your starting money");
        owners.owner(player.getOwnerId()).changeFortune(fortune);
        player.moneySettled();
    }

    public Player requirePlayer(){
        return player().orElseThrow(() -> new IllegalStateException("This isn't an Organization mode career"));
    }

    public Optional<Organization> playerOrganization(){
        return player().flatMap(p -> owners.ownershipsOf(p.getOwnerId()).stream().filter(Ownership::current).findFirst()).map(o -> organization(o.organizationId()));
    }
    public boolean isPlayers(long organizationId){
        return player != null && playerOrganization().filter(o -> o.getId() == organizationId).isPresent();
    }

    // How the player runs things, from next season on; their organization follows
    public void changePlayerStyle(ManagementStyle style){
        requireSetupOrStep(4, "Changing your management style");
        requirePlayer().changeStyle(style);
        playerOrganization().ifPresent(o -> o.takeStyle(style, upcomingYear()));
    }

    public void retirePlayer(){
        if(playerOrganization().isPresent())
            throw new IllegalStateException("Your organization needs a new owner first");
        requirePlayer().retire();
        player.leftOrganization();
    }

    // Somebody wants the player's organization, or nobody did
    public void recordSaleOffer(SaleOffer offer){
        requireOwnerMarket("Selling your organization");
        if(!isPlayers(offer.organizationId()) || offer.season() != upcomingYear())
            throw new IllegalArgumentException("That isn't an offer for your organization");
        player.offered(offer);
    }
    public void leftOrganization(){
        if(playerOrganization().isPresent())
            throw new IllegalStateException("You still own " + playerOrganization().get().getName());
        requirePlayer().leftOrganization();
    }

    // The player carries on as somebody else: their heir, or a new owner; they decide the same things themselves
    public Player nextPlayer(long ownerId, ManagementStyle style){
        requireOwnerMarket("Carrying on as another owner");
        Player before = requirePlayer();
        if(ownerId == before.getOwnerId() || before.getEarlierOwners().contains(ownerId))
            throw new IllegalArgumentException("You've been " + owners.owner(ownerId).getName() + " already");
        if(playerOrganization().isPresent())
            throw new IllegalStateException("Your organization needs a new owner first");
        owners.owner(ownerId);
        player = new Player(ownerId, style, false, false, null);
        before.getAreas().forEach(a -> player.run(a, true));
        player.wasBefore(before.getEarlierOwners());
        player.wasBefore(List.of(before.getOwnerId()));
        return player;
    }

    // Whether the player decides this for the organization, rather than its staff
    public boolean playerRuns(StaffArea area, long organizationId){
        return player != null && player.runs(area) && isPlayers(organizationId);
    }
    public void runArea(StaffArea area, boolean themselves){
        if(area == null)
            throw new IllegalArgumentException("Choose what to run");
        requirePlayer().run(area, themselves);
        if(area == StaffArea.LINEUPS && !themselves)
            List.copyOf(player.getResting()).forEach(d -> player.rest(d, false));
    }

    // Who stands in at one of the player's teams, in order; anyone left out comes after them, best first
    public void chooseStandIns(long teamId, List<Long> drivers){
        requireOwn(StaffArea.LINEUPS, activeTeam(teamId));
        if(drivers == null || new java.util.HashSet<>(drivers).size() != drivers.size())
            throw new IllegalArgumentException("List each driver once");
        drivers.forEach(this::activeDriver);
        player.chooseStandIns(teamId, drivers);
    }

    // Leaves a race driver out of their next race, if somebody can stand in
    public void restDriver(long driverId, boolean rested){
        int round = requireRacingRound("Choosing a lineup");
        SeatContract seat = raceContractOf(driverId, latestSeason().getYear(), round).orElseThrow(() -> new IllegalArgumentException(driver(driverId).getName() + " has no race seat"));
        requireOwn(StaffArea.LINEUPS, team(seat.getTeamId()));
        player.rest(driverId, rested);
    }
    public void restsTaken(){
        if(player != null)
            List.copyOf(player.getResting()).forEach(d -> player.rest(d, false));
    }

    // Who to offer an academy place this offseason, best first
    public void chooseAcademyTargets(List<Long> drivers){
        requireStep(9, "Choosing academy drivers");
        long own = playerOrganization().orElseThrow(() -> new IllegalStateException("You don't own an organization")).getId();
        if(!playerRuns(StaffArea.ACADEMY, own))
            throw new IllegalStateException("Your staff run your academy");
        if(drivers == null || new java.util.HashSet<>(drivers).size() != drivers.size())
            throw new IllegalArgumentException("List each driver once");
        drivers.forEach(this::activeDriver);
        player.chooseAcademyTargets(drivers);
    }
    public void academyTargetsDone(){
        if(player != null){
            player.chooseAcademyTargets(List.of());
            player.academyAnswered(null);
        }
    }
    // The drivers on the player's list have chosen; they see who, and can fill places left over
    public void academyAnswered(){
        requireStep(9, "Hearing back from academy drivers");
        List<Long> asked = requirePlayer().getAcademyTargets();
        player.academyAnswered(asked);
        player.chooseAcademyTargets(List.of());
    }

    // Places an academy may fill each offseason: what its style allows, or the most there are when the player picks
    public int academyPlaces(long organizationId){
        return playerRuns(StaffArea.ACADEMY, organizationId) ? rules.academy().offersByStyle().stream().mapToInt(i -> i).max().getAsInt()
            : rules.academy().offers(organization(organizationId).getManagementStyle());
    }

    private void requireOwn(StaffArea area, Team team){
        if(!isPlayers(team.getOrganizationId()))
            throw new IllegalArgumentException(team.getName() + " isn't your team");
        if(!playerRuns(area, team.getOrganizationId()))
            throw new IllegalStateException("Your staff decide this; take it over first");
    }

    // ---------------------------------------------------------------- offers for next season (2.0)

    private final Map<Long, OfferRefusal> offerRefusals = new LinkedHashMap<>();   // by driver, their latest

    // The season offers are for now; the one being played, or just played, comes before it
    public int offerYear(){
        return latestSeason().getYear() + 1;
    }
    public Optional<OfferRefusal> offerRefusal(long driverId){
        return Optional.ofNullable(offerRefusals.get(driverId)).filter(r -> r.season() == latestSeason().getYear());
    }
    public void recordRefusal(OfferRefusal refusal){
        activeDriver(refusal.driverId());
        offerRefusals.values().removeIf(r -> r.season() < latestSeason().getYear());
        offerRefusals.put(refusal.driverId(), refusal);
    }

    // Race seats at a team that nobody is signed for next season
    public int openSeatsNextSeason(long teamId){
        return series(team(teamId).getSeriesId()).seatsPerTeam() - raceDriversOf(teamId, offerYear(), 1).size();
    }

    // Balance minus the salaries already agreed for next season
    public long budgetNextSeason(long organizationId){
        return organization(organizationId).getBalance() - committedSalaries(organizationId, offerYear(), 1);
    }

    // The contract a driver has with the organization now (or had in the season just played)
    public Optional<SeatContract> currentDeal(long driverId, long organizationId){
        int year = latestSeason().getYear(), round = Math.min(completedRounds() + 1, latestSeason().roundCount());
        return contractsOfDriver(driverId).stream().filter(c -> c.getType() != ContractType.ENDURANCE && c.isActiveIn(year, round) && team(c.getTeamId()).getOrganizationId() == organizationId)
            .min(Comparator.comparing(SeatContract::getType));
    }

    // Signs one of the organization's own drivers for next season, at their team or another of
    // its teams, ahead of the market: during a season, or in offseason step 7. Any years left
    // with the organization are replaced.
    public SeatContract signOwnDriver(long driverId, long teamId, ContractType type, int seasons, long salary){
        if(phase() != Phase.IN_SEASON)
            requireStep(7, "Re-signing");
        Driver driver = activeDriver(driverId);
        Team team = activeTeam(teamId);
        long organizationId = team.getOrganizationId();
        int now = latestSeason().getYear(), next = now + 1;
        Optional<SeatContract> deal = currentDeal(driverId, organizationId);
        boolean member = academyOf(driverId, now).filter(a -> a.getOrganizationId() == organizationId).isPresent();
        if(deal.isEmpty() && !member)
            throw new IllegalArgumentException(driver.getName() + " doesn't drive for " + organization(organizationId).getName());
        if(type == ContractType.RESERVE ? deal.filter(c -> c.getType() == ContractType.RESERVE && c.getTeamId() == teamId).isEmpty() : type != ContractType.RACE)
            throw new IllegalArgumentException("Offers are for race seats, or another year in reserve at the same team");
        requireOpenTo(driverId, team.getSeriesId());
        if(type == ContractType.RACE && otherDiscipline(driverId, team.getSeriesId()).isPresent())
            throw new IllegalArgumentException(driver.getName() + " doesn't race " + discipline(team.getSeriesId()).getDisplayName().toLowerCase() + "s");
        List<SeatContract> ended = new ArrayList<>();
        try{
            for(SeatContract c : contractsOfDriver(driverId)){
                if(c.isTerminated() || !c.isActiveIn(next, 1) || c.getType() == ContractType.ENDURANCE || (type == ContractType.RESERVE && c.getType() == ContractType.RACE))
                    continue;
                if(team(c.getTeamId()).getOrganizationId() != organizationId)
                    throw new IllegalArgumentException(driver.getName() + " is already signed for " + next);
                if(c.getType() == ContractType.RACE && c.getStartSeason() >= (phase() == Phase.IN_SEASON ? now : next) && c.getEndSeason() > now)
                    throw new IllegalArgumentException(driver.getName() + " has only just signed: a new offer needs a year of the contract to pass");
                c.terminate(next, 0, ContractEndReason.EXTENDED);
                ended.add(c);
            }
            SeatContract contract = new SeatContract(seatContracts.size(), driverId, teamId, type, next, 1, next + seasons - 1, Collections.nCopies(seasons, salary), false, false, Optional.empty());
            return finishSigning(contract, driverId, team, type, next);
        }
        catch(RuntimeException e){
            ended.forEach(SeatContract::undoTermination);
            throw e;
        }
    }

    // ---------------------------------------------------------------- buyouts and the player's driver market (2.0)

    private final List<Buyout> buyouts = new ArrayList<>();   // oldest first
    private DriverMarket driverMarket;                        // only in offseason step 10, when the player runs it

    // ---------------------------------------------------------------- the player's offers (2.1)

    private static final int OFFER_SEASONS = 10;   // how many seasons of them are kept
    private final List<PastOffer> pastOffers = new ArrayList<>();   // oldest first

    public List<PastOffer> getPastOffers(){
        return Collections.unmodifiableList(pastOffers);
    }
    // The latest offer the player made a driver this offseason
    public Optional<PastOffer> lastOffer(long driverId){
        for(int i = pastOffers.size() - 1; i >= 0 && pastOffers.get(i).season() == upcomingYear(); i--)
            if(pastOffers.get(i).driverId() == driverId)
                return Optional.of(pastOffers.get(i));
        return Optional.empty();
    }
    // A new offer takes the place of one that's still out: without a trace if that never went out
    public void recordOffer(PastOffer offer){
        driver(offer.driverId());
        team(offer.teamId());
        pastOffers.removeIf(o -> o.season() <= offer.season() - OFFER_SEASONS
            || o.result() == PastOffer.Result.OUT && o.season() == offer.season() && o.round() == offer.round() && o.driverId() == offer.driverId());
        endOffer(offer.driverId(), PastOffer.Result.CHANGED, null);
        pastOffers.add(offer);
    }
    public void endOffer(long driverId, PastOffer.Result how, Long otherTeamId){
        for(int i = pastOffers.size() - 1; i >= 0 && pastOffers.get(i).season() == upcomingYear(); i--)
            if(pastOffers.get(i).driverId() == driverId && pastOffers.get(i).result() == PastOffer.Result.OUT)
                pastOffers.set(i, pastOffers.get(i).ended(how, otherTeamId));
    }

    public List<Buyout> getBuyouts(){
        return Collections.unmodifiableList(buyouts);
    }

    // What an organization pays to take a driver out of a contract that covers next season (see
    // TransferRules); nothing between its own teams
    public long buyout(SeatContract contract, long organizationId){
        if(phase() != Phase.OFFSEASON || team(contract.getTeamId()).getOrganizationId() == organizationId)
            return 0;
        int next = upcomingYear();
        long left = 0;
        for(int y = Math.max(next, contract.getStartSeason()); y <= contract.getEndSeason(); y++)
            left = Math.addExact(left, contract.salaryFor(y));
        return Math.round(left * (contract.getStartSeason() == next ? rules.transfers().newDeal() : rules.transfers().oldDeal()));
    }

    // Ends a driver's contract for a step up at another team, which pays the buyout
    public long buyOut(long contractId, long toTeamId){
        requireStep(10, "Buying a driver out");
        SeatContract contract = seatContract(contractId);
        Team from = team(contract.getTeamId()), to = activeTeam(toTeamId);
        long cost = buyout(contract, to.getOrganizationId());
        terminateContract(contractId, ContractEndReason.PROMOTED);
        if(cost > 0){
            organization(to.getOrganizationId()).adjustBalance(-cost);
            organization(from.getOrganizationId()).adjustBalance(cost);
            buyouts.add(new Buyout(upcomingYear(), contract.getDriverId(), from.getId(), toTeamId, cost));
        }
        return cost;
    }

    // Better pay for the seasons left on a contract, to keep a driver another team wants
    public SeatContract raisePay(long contractId, long salary){
        requireStep(10, "Matching an offer");
        SeatContract old = seatContract(contractId);
        int next = upcomingYear();
        if(old.isTerminated() || !old.isActiveIn(next, 1) || old.getType() != ContractType.RACE)
            throw new IllegalArgumentException("Only a race contract for next season can be improved");
        old.terminate(next, 0, ContractEndReason.EXTENDED);
        try{
            int seasons = old.getEndSeason() - next + 1;
            return finishSigning(new SeatContract(seatContracts.size(), old.getDriverId(), old.getTeamId(), ContractType.RACE, next, 1, old.getEndSeason(), Collections.nCopies(seasons, salary), old.isPayDriver(), old.hasReleaseClause(), Optional.empty()),
                old.getDriverId(), team(old.getTeamId()), ContractType.RACE, next);
        }
        catch(RuntimeException e){
            old.undoTermination();
            throw e;
        }
    }

    public Optional<DriverMarket> driverMarket(){
        return Optional.ofNullable(driverMarket);
    }
    public void setDriverMarket(DriverMarket market){
        if(market != null){
            requireStep(10, "The driver market");
            requirePlayer();
        }
        driverMarket = market;
    }

    // Who to offer a reserve place at one of the player's teams, best first
    public void chooseReserves(long teamId, List<Long> drivers){
        requireStep(10, "Choosing reserves");
        requireOwn(StaffArea.MARKET, activeTeam(teamId));
        if(drivers == null || new java.util.HashSet<>(drivers).size() != drivers.size())
            throw new IllegalArgumentException("List each driver once");
        drivers.forEach(this::activeDriver);
        player.chooseReserves(teamId, drivers);
    }
    public void reservesDone(){
        if(player != null)
            player.reservesDone();
    }

    // A team the player founds, outside the offseason's plan: any series with room
    public Team addPlayerTeam(String name, long seriesId, long organizationId, Nationality nationality, double rating, TrackAdjustments trackAdjustments){
        requireStep(4, "Founding a team");
        requireBeforePlan("Founding a team");
        requirePlayer();
        Series target = series(seriesId);
        if(activeTeamsIn(seriesId).size() >= target.getMaxTeams())
            throw new IllegalStateException(target.getName() + " already has its maximum of " + target.getMaxTeams() + " teams");
        return createTeam(name, seriesId, organizationId, nationality, rating, trackAdjustments);
    }

    void requireEngineerMarket(){
        if(offseasonStep != 10)   // their own year turns at the end of step 10, teams hire in step 11
            requireSetupOrStep(11, "Changing race engineers");
    }


    // Derived lookups, rebuilt from the maps above (never saved)
    private record RoundKey(int season, int round, long id){}
    private final Map<RoundKey, RaceResult> resultBySeries = new HashMap<>();
    private final Map<RoundKey, Lineup> lineupByTeam = new HashMap<>();
    private final Map<RoundKey, Lineup> lineupByDriver = new HashMap<>();
    private final Map<Long, CareerStats> careerCache = new HashMap<>();
    private final Map<Long, List<Long>> titlesByDriver = new HashMap<>();   // series each driver has won, from closed seasons

    // Offseason progress (stored facts, saved with the world)
    public static final int OFFSEASON_STEPS = 12;
    private int offseasonStep;                          // 1-12 during an offseason, 0 otherwise
    private Map<Long, List<Long>> upcomingCalendars;    // set in step 5 (or setup), used by startSeason
    private Map<Long, Map<Integer, RaceLength>> upcomingRaceLengths = Map.of();   // rounds with their own length, set with the calendars
    private Map<Long, List<Integer>> upcomingWeekends = Map.of();                  // each series' race rounds, set with the calendars
    private Map<Long, List<Integer>> upcomingWeeks = Map.of();                     // and the week of each race (the same as the rounds without doubled weeks)
    private String setupCalendarDraft;   // 2.1: the first season's calendars as the setup page's editor last left them (JSON), kept in the save until the start
    private Map<Long, Map<Integer, RaceFormat>> upcomingFormats = Map.of();         // 2.1: sprints and races with their own scoring, set with the calendars
    private Map<Long, java.util.Set<Integer>> upcomingGuestRaces = Map.of();      // weekends whose race is open to guests, set with the calendars
    private Map<Long, Map<Integer, String>> upcomingRaceNames = Map.of();          // races given a name, by series and weekend, set after the calendars
    private final Map<RoundKey, String> raceNames = new HashMap<>();               // named races of started seasons (series ID in the key); others use the track name
    private List<PlannedTeam> newTeamPlan;              // step 4: null until rolled, then the teams still to found

    // firstYear is the year of the first season
    public World(Rules rules, int firstYear){
        if(rules == null)
            throw new IllegalArgumentException("Rules must not be null");
        if(firstYear < 1)
            throw new IllegalArgumentException("First year must be positive");
        this.rules = rules;
        this.firstYear = firstYear;
    }

    // ---------------------------------------------------------------- time

    public Phase phase(){
        if(seasons.isEmpty())
            return Phase.SETUP;
        return latestSeason().isClosed() ? Phase.OFFSEASON : Phase.IN_SEASON;
    }

    // The season running now, or the last one played during the offseason
    public Optional<Season> currentSeason(){
        return seasons.isEmpty() ? Optional.empty() : Optional.of(latestSeason());
    }

    // The year of the next season to start; only meaningful between seasons
    public int upcomingYear(){
        requireOutsideSeason("The upcoming year");
        return seasons.isEmpty() ? firstYear : latestSeason().getYear() + 1;
    }

    // The season and round a contract signed now would start in: the next round of
    // the season in progress, or round 1 of the upcoming season between seasons
    public int signingYear(){
        return phase() == Phase.IN_SEASON ? latestSeason().getYear() : upcomingYear();
    }
    public int signingRound(){
        return phase() == Phase.IN_SEASON ? requireRacingRound("Signing a contract") : 1;
    }

    // Rounds of the current season that every series has finished
    public int completedRounds(){
        if(seasons.isEmpty())
            return 0;
        Season season = latestSeason();
        if(season.isClosed())
            return season.roundCount();
        int round = 0;
        while(round < season.roundCount() && roundComplete(season, round + 1))
            round++;
        return round;
    }

    private boolean roundComplete(Season season, int round){
        for(long seriesId : season.getCalendars().keySet())
            if(season.trackFor(seriesId, round).isPresent() && !resultBySeries.containsKey(new RoundKey(season.getYear(), round, seriesId)))
                return false;
        return true;
    }

    private Season latestSeason(){
        return seasons.get((long) seasons.size() - 1);
    }

    private int lastClosedYear(){
        return latestSeason().getYear();
    }

    private void requireSetup(String action){
        if(phase() != Phase.SETUP)
            throw new IllegalStateException(action + " is only possible before the first season");
    }

    private void requireOutsideSeason(String action){
        if(phase() == Phase.IN_SEASON)
            throw new IllegalStateException(action + " is only possible between seasons");
    }

    private void requireOffseason(String action){
        if(phase() != Phase.OFFSEASON)
            throw new IllegalStateException(action + " is only possible in the offseason");
    }

    private void requireInSeason(String action){
        if(phase() != Phase.IN_SEASON)
            throw new IllegalStateException(action + " is only possible during a season");
    }

    // The current offseason step (1-12), or 0 outside an offseason
    public int offseasonStep(){
        return phase() == Phase.OFFSEASON ? offseasonStep : 0;
    }

    // Moves to the next offseason step; steps never repeat or go back
    public int advanceOffseason(){
        requireOffseason("Advancing the offseason");
        if(offseasonStep >= OFFSEASON_STEPS)
            throw new IllegalStateException("The offseason is at its last step; start the season");
        if(offseasonStep == 1)
            for(Organization organization : organizations.values())
                if(organization.isActive() && financesFor(organization.getId(), lastClosedYear()).isEmpty())
                    throw new IllegalStateException("Organization " + organization.getId() + "'s season finances must be settled first");
        if(offseasonStep == 4){
            if(newTeamPlan == null)
                throw new IllegalStateException("New teams must be planned before the offseason moves on");
            if(!newTeamPlan.isEmpty())
                throw new IllegalStateException(newTeamPlan.size() + " planned team(s) must be founded first");
            newTeamPlan = null;
        }
        if(offseasonStep == 10)
            for(Team team : teams.values())
                if(team.getStatus() == TeamStatus.ACTIVE && openRaceSeats(team.getId()) > 0)
                    throw new IllegalStateException("Team " + team.getId() + " still has an open race seat; every seat must be filled in the market");
        return ++offseasonStep;
    }

    private void requireStep(int step, String action){
        requireOffseason(action);
        if(offseasonStep != step)
            throw new IllegalStateException(action + " happens in offseason step " + step + "; the offseason is at step " + offseasonStep);
    }

    // The user's structural additions (pyramids, series) come before the new-team plan,
    // so the plan covers every series
    private void requireBeforePlan(String action){
        if(phase() == Phase.OFFSEASON && newTeamPlan != null)
            throw new IllegalStateException(action + " happens before new teams are planned this offseason");
    }

    // Free during setup; in step `step` of an offseason; never during a season
    private void requireSetupOrStep(int step, String action){
        if(phase() == Phase.SETUP)
            return;
        if(phase() == Phase.IN_SEASON)
            throw new IllegalStateException(action + " is only possible between seasons");
        requireStep(step, action);
    }

    // The round about to run; throws if every round has run and the season only needs closing
    private int requireRacingRound(String action){
        requireInSeason(action);
        int round = completedRounds() + 1;
        if(round > latestSeason().roundCount())
            throw new IllegalStateException("Every round of " + latestSeason().getYear() + " has run; close the season first");
        return round;
    }

    // ---------------------------------------------------------------- universe structure

    // The first pyramid must have prestige 1.0; every later one must be below it
    public Pyramid addPyramid(String name, double prestige){
        requireSetupOrStep(4, "Adding a pyramid");
        requireBeforePlan("Adding a pyramid");
        Pyramid pyramid = new Pyramid(pyramids.isEmpty() ? 0 : java.util.Collections.max(pyramids.keySet()) + 1, name, prestige);   // a removed pyramid leaves a gap (1.3)
        if(pyramids.isEmpty() && pyramid.getPrestige() != 1.0)
            throw new IllegalArgumentException("The first pyramid must have prestige 1.0");
        if(!pyramids.isEmpty() && pyramid.getPrestige() >= 1.0)
            throw new IllegalArgumentException("Only the first pyramid has prestige 1.0");
        pyramid.changeAbbreviation(Labels.abbreviation(name, pyramidAbbreviations(-1)));
        pyramids.put(pyramid.getID(), pyramid);
        return pyramid;
    }

    // 1.3: a pyramid with no series can be removed (in setup, or at the additions pause before
    // new teams are planned); the 1.0 pyramid goes last, since every other pyramid sits below it
    public void removePyramid(long pyramidId){
        requireSetupOrStep(4, "Removing a pyramid");
        requireBeforePlan("Removing a pyramid");
        Pyramid target = pyramid(pyramidId);
        if(series.values().stream().anyMatch(s -> s.getPyramidId() == pyramidId))
            throw new IllegalArgumentException(target.getName() + " still has series; remove them first");
        if(target.getPrestige() == 1.0 && pyramids.size() > 1)
            throw new IllegalArgumentException(target.getName() + " is the top pyramid (prestige 1.0), so it goes last");
        pyramids.remove(pyramidId);
    }

    // From the coming season: 1 for no stages, or races split into equal stages with
    // stage points (from the scoring system) at each stage's end before the finish
    public void changeStages(long seriesId, int stages){
        requireSetupOrStep(4, "Changing a series' stages");
        requireNotClass(seriesId, "its stages");
        if(stages < 1 || stages > Series.MAX_STAGES)
            throw new IllegalArgumentException("Stages must be from 1 (none) to " + Series.MAX_STAGES);
        for(Series member : classGroup(seriesId))
            member.changeStages(stages);
    }

    // From the coming season; null turns playoffs off. Seasons already played keep the
    // format they started with. The calendars must then leave a regular season.
    public void changePlayoffs(long seriesId, PlayoffFormat playoffs){
        requireSetupOrStep(4, "Changing a series' playoffs");
        requireNotClass(seriesId, "its format");
        if(playoffs != null && classGroup(seriesId).size() > 1)
            throw new IllegalArgumentException(series(seriesId).getName() + " has classes, so it can't have playoffs");
        series(seriesId).changePlayoffs(playoffs);
    }

    // From the coming season; null makes it an ordinary series again. Each class sets its own.
    public void changeSpec(long seriesId, Double share){
        requireSetupOrStep(4, "Making a series spec");
        Series target = series(seriesId);
        target.changeSpec(share);
        if(target.isSpec())   // 2.0: everyone moves to the common powertrain
            for(Powertrain p : activePowertrainsIn(seriesId))
                retirePowertrain(p.getId());
    }

    // 2.1: whether a spec series stays spec whatever its teams think. Making it an ordinary series lifts it.
    public void changeSpecLock(long seriesId, boolean locked){
        requireSetupOrStep(4, "Locking a series as spec");
        series(seriesId).changeSpecLock(locked);
    }

    // ---------------------------------------------------------------- cars (2.0)

    // 2.1: only women may race in it, or anyone, from the coming season. Men already there lose their
    // contracts in offseason step 6; each class has its own setting. Setup only before the drivers arrive.
    public void changeWomenOnly(long seriesId, boolean womenOnly){
        requireSetupOrStep(4, "Making a series women only");
        Series target = series(seriesId);
        if(womenOnly && phase() == Phase.SETUP && contractsIn(seriesId).anyMatch(c -> driver(c.getDriverId()).getGender() != Gender.FEMALE))
            throw new IllegalStateException(target.getName() + " already has men signed; make it women only before the drivers arrive, or in an offseason");
        target.changeWomenOnly(womenOnly);
    }
    private java.util.stream.Stream<SeatContract> contractsIn(long seriesId){
        return seatContracts.values().stream().filter(c -> team(c.getTeamId()).getSeriesId() == seriesId);
    }

    // Whether the series is open to the driver's gender
    public boolean openToGender(long driverId, long seriesId){
        return !series(seriesId).isWomenOnly() || driver(driverId).getGender() == Gender.FEMALE;
    }
    private void requireOpenTo(long driverId, long seriesId){
        if(!openToGender(driverId, seriesId))
            throw new IllegalArgumentException("Only women can race in " + series(seriesId).getName());
    }

    // Electric powertrains or not, from the coming season. Each class has its own setting.
    // PowertrainEngine replaces the old kind once the teams are known.
    public void changeElectric(long seriesId, boolean electric){
        requireSetupOrStep(4, "Changing a series' powertrains");
        series(seriesId).changeElectric(electric);
    }

    // Pit stops on (with these tyres) or off (null), from the coming season; a series' classes follow it
    public void changeTyres(long seriesId, TyreSupply tyres){
        requireSetupOrStep(4, "Changing a series' pit stops");
        requireNotClass(seriesId, "its pit stops");
        for(Series member : classGroup(seriesId))
            member.changeTyres(tyres);
    }

    // Safety cars and red flags on or off from the coming season; a series' classes follow it
    public void changeSafetyCars(long seriesId, boolean on){
        requireSetupOrStep(4, "Changing a series' safety cars");
        requireNotClass(seriesId, "its safety cars");
        for(Series member : classGroup(seriesId))
            member.changeSafetyCars(on);
    }

    // The chance of rain at a track and its layouts; null goes back to its country's
    public void changeRainChance(long trackId, Double chance){
        requireSetupOrStep(4, "Changing a track's chance of rain");
        requireMainTrack(trackId).changeRainChance(chance);
    }

    // What already happened in a race another class has run, if any: they share its weather and
    // safety cars
    public Optional<RaceConditions> sharedConditions(long seriesId, int year, int round){
        for(Series member : classGroup(hostOf(seriesId).getId())){
            RaceResult other = resultBySeries.get(new RoundKey(year, round, member.getId()));
            if(other != null && member.getId() != seriesId)
                return Optional.of(other.getConditions().scaled(other.getTotalLaps(), totalLapsFor(seriesId, year, round)));
        }
        return Optional.empty();
    }

    // The tyre and pit stop costs of a race, if its series has pit stops this season
    public Optional<RaceStrategy> strategyFor(long seriesId, int year, int round){
        Season season = season(year);
        return season.tyresFor(seriesId).map(tyres -> {
            Track track = track(season.trackFor(seriesId, round).getAsLong());
            return new RaceStrategy(rules.pit(), tyres, totalLapsFor(seriesId, year, round), track.getLengthMetres(year) / 1000.0, lapMillisFor(seriesId, track, year),
                rules.timing().gapFactor(), rules.progression().teamCenter());
        });
    }

    public void changePitCrew(long teamId, double rating){
        requireStepOrDevelopment(2, "Changing a pit crew");
        activeTeam(teamId).changePitCrew(rating);
    }

    // A powertrain for a series, built by an organization racing there (null: the independent supplier)
    public Powertrain addPowertrain(long seriesId, Long organizationId, double performance, double reliability){
        requireSupplierChoice("Building a powertrain");
        Series target = series(seriesId);
        if(target.isSpec())
            throw new IllegalStateException(target.getName() + " is a spec series: every team races the same powertrain");
        if(organizationId != null && activeTeamsIn(seriesId).stream().noneMatch(t -> t.getOrganizationId() == organizationId))
            throw new IllegalStateException(organization(organizationId).getName() + " has no team in " + target.getName());
        if(activePowertrainsIn(seriesId).stream().anyMatch(p -> p.getOrganizationId().equals(Optional.ofNullable(organizationId))))
            throw new IllegalStateException(target.getName() + " already has that supplier");
        Powertrain powertrain = new Powertrain(powertrains.size(), seriesId, organizationId, target.isElectric(), upcomingYear(), performance, reliability);
        powertrains.put(powertrain.getId(), powertrain);
        return powertrain;
    }

    public void changePowertrain(long powertrainId, double performance, double reliability){
        requireCarChange("Changing a powertrain");
        Powertrain powertrain = activePowertrain(powertrainId);
        powertrain.change(performance, reliability);
        for(Team team : activeTeamsIn(powertrain.getSeriesId()))
            refreshCar(team);
    }

    // Its teams are left without one until they're supplied again; their cars are no slower meanwhile
    public void retirePowertrain(long powertrainId){
        requireSupplierChoice("Ending a powertrain");
        Powertrain powertrain = activePowertrain(powertrainId);
        for(Team team : activeTeamsIn(powertrain.getSeriesId()))
            if(team.getPowertrainId().filter(id -> id == powertrainId).isPresent())
                fit(team, null, true);
        powertrain.retire(upcomingYear() - 1);
    }

    // The powertrain a team races from the coming season. A team that had none keeps its
    // car's speed; one changing supplier gets what the new one is worth.
    public void supplyTeam(long teamId, long powertrainId){
        requireSupplierChoice("Choosing a powertrain");
        Team team = activeTeam(teamId);
        Powertrain powertrain = activePowertrain(powertrainId);
        if(powertrain.getSeriesId() != team.getSeriesId())
            throw new IllegalArgumentException("A team buys its powertrain within its own series");
        if(team.getPowertrainId().filter(id -> id == powertrainId).isEmpty())
            fit(team, powertrain, team.getPowertrainId().isEmpty());
    }

    private void fit(Team team, Powertrain powertrain, boolean keepRating){
        double next = powertrain == null ? rules.progression().teamCenter() : powertrain.getPerformance();
        CarParts parts = keepRating ? rules.car().keepingRating(team.getCarParts(), powertrainPerformance(team), next) : team.getCarParts();
        team.changeCar(parts, powertrain == null ? null : powertrain.getId());
        refreshCar(team);
    }

    public void changeCarParts(long teamId, CarParts parts){
        requireCarChange("Changing car parts");
        if(parts == null)
            throw new IllegalArgumentException("Car parts must not be null");
        Team team = activeTeam(teamId);
        team.changeCar(parts, team.getPowertrainId().orElse(null));
        refreshCar(team);
    }

    private double powertrainPerformance(Team team){
        return team.getPowertrainId().map(id -> powertrain(id).getPerformance()).orElse(rules.progression().teamCenter());
    }

    // A team's rating and track strengths always follow from its parts and powertrain
    private void refreshCar(Team team){
        team.changeRating(Math.round(rules.car().rating(team.getCarParts(), powertrainPerformance(team)) * 1_000_000.0) / 1_000_000.0);
        team.changeTrackAdjustments(rules.car().trackStrengths(team.getCarParts()));
    }

    // The car a team would start a season with now
    private TeamRatingSnapshot carNow(Team team){
        double center = rules.progression().teamCenter();
        double power = team.getPowertrainId().map(id -> powertrain(id).getReliability()).orElse(center);
        return new TeamRatingSnapshot(team.getRating(), team.getTrackAdjustments(), rules.car().breakdownFactor(team.getCarParts().reliability(), power, center), team.getPowertrainId().orElse(null),
            rules.pit().tyreWear(team.getCarParts().chassis(), center), team.getPitCrew());
    }

    private Powertrain activePowertrain(long id){
        Powertrain powertrain = powertrain(id);
        if(!powertrain.isActive())
            throw new IllegalStateException("Powertrain " + id + " is no longer made");
        return powertrain;
    }

    public Powertrain powertrain(long id){
        return find(powertrains, id, "powertrain");
    }
    public List<Powertrain> powertrains(){
        return List.copyOf(powertrains.values());
    }
    public List<Powertrain> powertrainsOf(long seriesId){
        return powertrains.values().stream().filter(p -> p.getSeriesId() == seriesId).toList();
    }
    public List<Powertrain> activePowertrainsIn(long seriesId){
        return powertrains.values().stream().filter(p -> p.getSeriesId() == seriesId && p.isActive()).toList();
    }

    // 1.3: cars, karts or motorbikes, from the coming season; a class follows its series. A
    // series' calendar must suit it (Discipline.racesAt), checked when calendars are set.
    public void changeDiscipline(long seriesId, Discipline discipline){
        requireSetupOrStep(4, "Changing what a series races");
        Series target = series(seriesId);
        if(target.isClass())
            throw new IllegalArgumentException(target.getName() + " is a class of " + series(target.getHostSeriesId().get()).getName() + " and races what it races");
        target.changeDiscipline(Discipline.orCar(discipline));
    }

    public Discipline discipline(long seriesId){
        return hostOf(seriesId).getDiscipline();
    }

    // The car a team raced in a series' race in a season: its starting rating and specialties,
    // or in a spec series the common car plus the season's share of its own. A team racing in its
    // own series (or class) takes that series' setting; a guest takes the race's.
    public TeamRatingSnapshot carRating(Season season, long teamId, long raceSeriesId){
        TeamRatingSnapshot rating = season.startingTeamRating(teamId).orElseThrow(() -> new IllegalStateException("Team " + teamId + " has no starting rating"));
        long own = team(teamId).getSeriesId();
        long seriesId = hostOf(own).getId() == hostOf(raceSeriesId).getId() ? own : raceSeriesId;
        Optional<Double> share = season.specShareFor(seriesId);
        return share.isPresent() ? rating.inSpecSeries(share.get(), rules.progression().teamCenter()) : rating;
    }

    // Future races only: past results keep their own lap counts
    public void changeRaceLength(long seriesId, RaceLength raceLength){
        requireSetupOrStep(4, "Changing a race length");
        requireNotClass(seriesId, "its race length");
        for(Series member : classGroup(seriesId))
            member.changeRaceLength(raceLength);
    }

    public ScoringSystem addScoringSystem(String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff){
        return addScoringSystem(name, racePoints, poleBonus, fastestLapBonus, fastestLapCutoff, List.of());
    }

    // stagePoints: by position at the end of each stage before the finish (series with stages)
    public ScoringSystem addScoringSystem(String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff, List<Integer> stagePoints){
        return addScoringSystem(name, racePoints, poleBonus, fastestLapBonus, fastestLapCutoff, stagePoints, List.of(), 0, 0);
    }
    // 2.1: qualifyingPoints by grid position; bonuses for leading a lap and for leading the most
    public ScoringSystem addScoringSystem(String name, List<Integer> racePoints, int poleBonus, int fastestLapBonus, int fastestLapCutoff, List<Integer> stagePoints,
                                          List<Integer> qualifyingPoints, int ledLapBonus, int mostLapsLedBonus){
        requireScoring("Adding a scoring system");   // 1.3.1: was step 4; the new teams, so the grids, are known by now
        ScoringSystem system = new ScoringSystem(scoringSystems.size(), name, racePoints, poleBonus, fastestLapBonus, fastestLapCutoff, stagePoints,
            qualifyingPoints, ledLapBonus, mostLapsLedBonus);
        scoringSystems.put(system.getId(), system);
        return system;
    }

    // One tier-1 series per pyramid; a tier-N series needs a tier N-1 series in the same pyramid
    public Series addSeries(String name, long pyramidId, int tier, int carsPerTeam, int minTeams, int maxTeams, long scoringSystemId, RaceLength raceLength){
        return addSeries(name, pyramidId, tier, carsPerTeam, minTeams, maxTeams, scoringSystemId, raceLength, 1, null, null, Discipline.CAR);
    }

    // 1.3.1: with its other settings, all checked before the series is added, so a bad setting
    // (e.g. too many stages) leaves no half-made series behind
    public Series addSeries(String name, long pyramidId, int tier, int carsPerTeam, int minTeams, int maxTeams, long scoringSystemId, RaceLength raceLength,
                            int stages, PlayoffFormat playoffs, Double specShare, Discipline discipline){
        requireSetupOrStep(4, "Adding a series");
        requireBeforePlan("Adding a series");
        Series newSeries = new Series(series.size(), name, pyramidId, tier, carsPerTeam, minTeams, maxTeams, scoringSystemId, raceLength);
        pyramid(pyramidId);
        scoringSystem(scoringSystemId);
        if(minTeams < rules.universe().minTeamsFloor())
            throw new IllegalArgumentException("Minimum teams must be at least " + rules.universe().minTeamsFloor());
        boolean tierAboveExists = series.values().stream().anyMatch(s -> s.getPyramidId() == pyramidId && s.getTier() == tier - 1);
        if(tier == 1 && series.values().stream().anyMatch(s -> s.getPyramidId() == pyramidId && s.getTier() == 1))
            throw new IllegalArgumentException("Pyramid " + pyramidId + " already has a tier-1 series");
        if(tier > 1 && !tierAboveExists)
            throw new IllegalArgumentException("A tier-" + tier + " series needs a tier-" + (tier - 1) + " series in the same pyramid");
        newSeries.changeStages(stages);
        newSeries.changePlayoffs(playoffs);
        newSeries.changeSpec(specShare);
        newSeries.changeDiscipline(Discipline.orCar(discipline));
        newSeries.changeAbbreviation(Labels.abbreviation(name, seriesAbbreviations(-1)));
        series.put(newSeries.getId(), newSeries);
        return newSeries;
    }

    // Scoring systems never change once made; a series switches to another one for the
    // coming season, and past results keep the system that scored them. A series' classes
    // switch with it.
    public void changeScoringSystem(long seriesId, long scoringSystemId){
        requireScoring("Changing a scoring system");
        Series target = requireNotClass(seriesId, "its scoring");
        scoringSystem(scoringSystemId);
        for(Series member : classGroup(target.getId()))
            member.changeScoringSystem(scoringSystemId);
    }

    // ---------------------------------------------------------------- classes
    //
    // A class is a series of its own (its own teams, cars per team, team limits, standings
    // and title) that races in its host's races: same pyramid and tier, calendar, race
    // lengths, scoring and stages, which it follows. Each class is ordered among its own
    // cars; a slower class (pace offset) completes fewer laps. No playoffs with classes.

    // Adds a class to a series, in setup or step 4 before new teams are planned; it gets
    // required teams up to its minimum like any new series. If the host has no class name
    // yet, hostClassName names its own class (e.g. "Hypercar" for the first, "LMGT3" added).
    public Series addClass(long hostSeriesId, String hostClassName, String className, int carsPerTeam, int minTeams, int maxTeams, double paceOffset){
        requireSetupOrStep(4, "Adding a class");
        requireBeforePlan("Adding a class");
        Series host = requireNotClass(hostSeriesId, "a class of its own");
        if(host.getPlayoffs().isPresent())
            throw new IllegalArgumentException(host.getName() + " has playoffs; a series with classes can't");
        if(minTeams < rules.universe().minTeamsFloor())
            throw new IllegalArgumentException("Minimum teams must be at least " + rules.universe().minTeamsFloor());
        if(host.getClassName().isEmpty())
            host.nameClass(hostClassName);
        Series added = new Series(series.size(), host.getName() + " " + (className == null ? "" : className.strip()), host.getPyramidId(), host.getTier(),
            carsPerTeam, minTeams, maxTeams, host.getScoringSystemId(), host.getRaceLength());
        added.makeClassOf(host.getId(), className, paceOffset);
        for(Series member : classGroup(host.getId()))
            if(member.getClassName().orElse("").equalsIgnoreCase(added.getClassName().get()))
                throw new IllegalArgumentException(host.getName() + " already has a " + added.getClassName().get() + " class");
        added.changeStages(host.getStages());
        added.changeTyres(host.getTyres().orElse(null));
        added.changeSafetyCars(host.hasSafetyCars());
        added.changeAbbreviation(Labels.abbreviation(added.getName(), seriesAbbreviations(-1)));
        series.put(added.getId(), added);
        return added;
    }

    // A class's pace from the coming season (setup or step 4)
    public void changePaceOffset(long seriesId, double paceOffset){
        requireSetupOrStep(4, "Changing a class's pace");
        Series target = series(seriesId);
        if(!target.isClass())
            throw new IllegalArgumentException(target.getName() + " isn't a class; its pace is the series' own");
        target.makeClassOf(target.getHostSeriesId().get(), target.getClassName().get(), paceOffset);
    }

    // Renames a series' class (setup or step 4); the series' own name is unchanged
    public void renameClass(long seriesId, String className){
        requireSetupOrStep(4, "Renaming a class");
        Series target = series(seriesId);
        if(!target.isClass() && classGroup(seriesId).size() == 1)
            throw new IllegalArgumentException(target.getName() + " has no classes");
        target.nameClass(className);
    }

    // The host and every class racing with it, host first, then by pace (fastest first)
    public List<Series> classGroup(long seriesId){
        Series host = hostOf(seriesId);
        List<Series> group = new ArrayList<>();
        group.add(host);
        series.values().stream().filter(s -> s.getHostSeriesId().filter(h -> h == host.getId()).isPresent())
            .sorted(Comparator.comparingDouble(Series::getPaceOffset).thenComparingLong(Series::getId)).forEach(group::add);
        return List.copyOf(group);
    }

    // The series whose races a series runs in: its host for a class, itself otherwise
    public Series hostOf(long seriesId){
        Series target = series(seriesId);
        return target.getHostSeriesId().map(this::series).orElse(target);
    }

    private Series requireNotClass(long seriesId, String what){
        Series target = series(seriesId);
        if(target.isClass())
            throw new IllegalArgumentException(target.getName() + " is a class of " + series(target.getHostSeriesId().get()).getName() + " and follows it for " + what);
        return target;
    }

    // Average lap time for a series at a track in a season: its tier's speed, slowed by a class's pace offset
    public double lapMillisFor(long seriesId, Track track, int year){
        Series target = series(seriesId);
        return rules.timing().lapMillis(track.getLengthMetres(year), track.getTrackType(year), target.getTier()) * (1 + target.getPaceOffset())
            / rules.timing().speedFactor(discipline(seriesId));   // 1.3: karts and motorbikes are slower
    }

    // ---------------------------------------------------------------- editing the universe
    //
    // In setup or offseason step 4. A rename between seasons keeps the old name for
    // the seasons it was used in, so history shows the name at the time; in setup it
    // simply replaces the name. Prestige, tiers, pyramids and track types never change.

    // The final season of names replaced now, or null in setup
    private Integer lastSeasonOfOldName(){
        return phase() == Phase.SETUP ? null : lastClosedYear();
    }

    public void renamePyramid(long pyramidId, String newName){
        requireSetupOrStep(4, "Renaming a pyramid");
        pyramid(pyramidId).rename(newName, lastSeasonOfOldName());
    }

    public void renameSeries(long seriesId, String newName){
        requireSetupOrStep(4, "Renaming a series");
        series(seriesId).rename(newName, lastSeasonOfOldName());
    }

    // Folded teams and inactive organizations keep the names they ended with
    public void renameTeam(long teamId, String newName){
        requireSetupOrStep(4, "Renaming a team");
        activeTeam(teamId).rename(newName, lastSeasonOfOldName());
    }

    public void renameOrganization(long organizationId, String newName){
        requireSetupOrStep(4, "Renaming an organization");
        Organization organization = organization(organizationId);
        if(!organization.isActive())
            throw new IllegalStateException("Organization " + organizationId + " is inactive");
        organization.rename(newName, lastSeasonOfOldName());
    }

    // New limits apply from the coming season, before new teams are planned: a series
    // below a raised minimum gains required teams; one above a lowered maximum keeps
    // its teams (none are removed) but can't expand until it's below the maximum again
    public void changeTeamLimits(long seriesId, int minTeams, int maxTeams){
        requireSetupOrStep(4, "Changing a series' team limits");
        requireBeforePlan("Changing a series' team limits");
        if(phase() == Phase.SETUP)
            requireNoDrivers();
        Series target = series(seriesId);
        if(minTeams < rules.universe().minTeamsFloor())
            throw new IllegalArgumentException("Minimum teams must be at least " + rules.universe().minTeamsFloor());
        if(phase() == Phase.SETUP && activeTeamsIn(seriesId).size() > maxTeams)
            throw new IllegalArgumentException(target.getName() + " already has " + activeTeamsIn(seriesId).size() + " teams; remove some first");
        target.changeTeamLimits(minTeams, maxTeams);
    }

    // From the coming season, before new teams are planned. With fewer cars, each team
    // keeps its highest-rated contracted drivers; the others' race contracts end (seat
    // removed, nothing more paid) and they join the market. With more, the market fills
    // the new seats.
    public void changeCarsPerTeam(long seriesId, int carsPerTeam){
        requireSetupOrStep(4, "Changing a series' cars per team");
        requireBeforePlan("Changing a series' cars per team");
        if(phase() == Phase.SETUP)
            requireNoDrivers();
        Series target = series(seriesId);
        target.changeCarsPerTeam(carsPerTeam);
        trimSeats(target);
    }

    // Shared cars (1.1): from the coming season, before new teams are planned. Seats per team
    // are cars × drivers per car; fewer seats cut contracts as for fewer cars, more are filled
    // by the market. Each car's crew shares its result, and every crew member scores its points.
    public void changeDriversPerCar(long seriesId, int driversPerCar){
        requireSetupOrStep(4, "Changing a series' drivers per car");
        requireBeforePlan("Changing a series' drivers per car");
        if(phase() == Phase.SETUP)
            requireNoDrivers();
        Series target = series(seriesId);
        target.changeDriversPerCar(driversPerCar);
        trimSeats(target);
    }

    // With fewer seats, each team keeps its highest-rated contracted drivers; the others' race
    // contracts end (seat removed, nothing more paid) and they join the market
    private void trimSeats(Series target){
        if(phase() == Phase.SETUP)
            return;
        int upcoming = upcomingYear();
        int seats = target.seatsPerTeam();
        for(Team team : activeTeamsIn(target.getId())){
            List<SeatContract> held = contractsOfTeam(team.getId()).stream()
                .filter(c -> c.getType() == ContractType.RACE && !c.isTerminated() && c.getEndSeason() >= upcoming)
                .sorted(Comparator.comparingDouble((SeatContract c) -> driver(c.getDriverId()).getRating()).reversed().thenComparingLong(SeatContract::getId))
                .toList();
            for(SeatContract surplus : held.subList(Math.min(seats, held.size()), held.size())){
                surplus.terminate(upcoming, 0, ContractEndReason.SEAT_REMOVED);
                refreshStatus(driver(surplus.getDriverId()));
            }
        }
    }

    public Track addTrack(String name, Nationality country, TrackType trackType, int lengthMetres){
        return addTrack(name, country, trackType, lengthMetres, Discipline.CAR);
    }

    // 1.3: a kart or motorbike track (CAR for a circuit)
    public Track addTrack(String name, Nationality country, TrackType trackType, int lengthMetres, Discipline discipline){
        requireSetupOrStep(4, "Adding a track");
        long id = tracks.isEmpty() ? 0 : java.util.Collections.max(tracks.keySet()) + 1;   // a removed track leaves a gap (1.3)
        Track track = new Track(id, name, country, trackType, lengthMetres);
        track.changeDiscipline(discipline);
        tracks.put(track.getId(), track);
        return track;
    }

    // 1.3: what a track is built for, only while it has never been on a calendar
    public void changeTrackDiscipline(long trackId, Discipline discipline){
        requireSetupOrStep(4, "Changing what a track is built for");
        Track track = track(trackId);
        if(track.getDiscipline() == Discipline.orCar(discipline))
            return;
        if(trackUsed(trackId))
            throw new IllegalArgumentException(track.getName() + " has been on a calendar, so it stays a " + track.getDiscipline().getTrackName());
        track.changeDiscipline(discipline);
    }

    // 1.3: renaming a track, in setup, at the additions pause or at the calendars pause;
    // past races keep the name they ran under
    public void renameTrack(long trackId, String newName){
        if(track(trackId).isLayout())
            throw new IllegalArgumentException(track(trackId).getName() + " takes its name from its track; rename the track or the layout");
        if(phase() == Phase.OFFSEASON && offseasonStep() == 5)
            track(trackId).rename(newName, lastSeasonOfOldName());
        else{
            requireSetupOrStep(4, "Renaming a track");
            track(trackId).rename(newName, lastSeasonOfOldName());
        }
    }

    // 1.3: a track's country, type and length, from the coming season (in setup, at the
    // additions pause); past races keep the layout they ran on
    public void changeTrack(long trackId, Nationality country, TrackType trackType, int lengthMetres){
        requireSetupOrStep(4, "Changing a track");
        Track track = track(trackId);
        if(track.isLayout() && country != track.getCountry())
            throw new IllegalArgumentException(track.getName() + " is in the same country as " + track.getMain().getName() + "; change it there");
        track.changeLayout(new Track.Layout(country, trackType, lengthMetres), lastSeasonOfOldName());
        for(Track layout : layoutsOf(trackId))
            if(layout != track && layout.getCountry() != country && !track.isLayout())   // 1.4: a track's layouts are all in its country
                layout.changeLayout(new Track.Layout(country, layout.getTrackType(), layout.getLengthMetres()), lastSeasonOfOldName());
    }

    // ---------------------------------------------------------------- track layouts (1.4)

    // A main track's layouts, itself first; for a layout, those of its main track
    public List<Track> layoutsOf(long trackId){
        Track main = track(trackId).getMain();
        List<Track> layouts = new ArrayList<>(List.of(main));
        for(Track t : tracks.values())
            if(t.isLayout() && t.getMain() == main)
                layouts.add(t);
        return List.copyOf(layouts);
    }

    // A new layout of a track, in setup or at the additions pause like a new track
    public Track addLayout(long mainTrackId, String layoutName, TrackType trackType, int lengthMetres, Discipline discipline){
        requireSetupOrStep(4, "Adding a layout");
        Track main = requireMainTrack(mainTrackId);
        requireFreeLayoutName(main, layoutName, null);
        Track layout = addTrack(main.getName() + " " + layoutName.strip(), main.getCountry(), trackType, lengthMetres, discipline);
        layout.joinTo(main, layoutName);
        return layout;
    }

    // Makes a separate track a layout of another. Its races, calendars and earlier layouts
    // stay with it; separateLayout undoes it.
    public void joinTrack(long trackId, long mainTrackId, String layoutName){
        requireSetupOrStep(4, "Joining tracks");
        Track track = track(trackId);
        Track main = requireMainTrack(mainTrackId);
        if(track == main)
            throw new IllegalArgumentException("A track can't be a layout of itself");
        if(track.isLayout())
            throw new IllegalArgumentException(track.getName() + " is already a layout");
        if(layoutsOf(trackId).size() > 1)
            throw new IllegalArgumentException(track.getName() + " has layouts of its own; make them separate tracks first");
        if(track.getCountry() != main.getCountry())
            throw new IllegalArgumentException(track.getName() + " and " + main.getName() + " are in different countries");
        requireFreeLayoutName(main, layoutName, null);
        track.joinTo(main, layoutName);
    }

    // A layout becomes a track of its own again, under its own name
    public void separateLayout(long trackId){
        requireSetupOrStep(4, "Separating a layout");
        Track track = track(trackId);
        if(!track.isLayout())
            throw new IllegalArgumentException(track.getName() + " isn't a layout of another track");
        track.joinTo(null, null);
    }

    // A layout's name, wherever it's shown (past races too); null clears a main track's own.
    // Allowed whenever a track can be renamed.
    public void renameLayout(long trackId, String layoutName){
        if(!(phase() == Phase.OFFSEASON && offseasonStep() == 5))
            requireSetupOrStep(4, "Renaming a layout");
        Track track = track(trackId);
        if(layoutName != null && !layoutName.isBlank())
            requireFreeLayoutName(track.getMain(), layoutName, track);
        track.nameLayout(layoutName);
    }

    private Track requireMainTrack(long trackId){
        Track main = track(trackId);
        if(main.isLayout())
            throw new IllegalArgumentException(main.getName() + " is itself a layout of " + main.getMain().getName());
        return main;
    }

    private void requireFreeLayoutName(Track main, String layoutName, Track except){
        if(layoutName == null || layoutName.isBlank())
            throw new IllegalArgumentException("A layout needs a name");
        for(Track t : layoutsOf(main.getId()))
            if(t != except && t.getLayoutName().filter(n -> n.equalsIgnoreCase(layoutName.strip())).isPresent())
                throw new IllegalArgumentException(main.getName() + " already has a layout called " + layoutName.strip());
    }

    // 1.3: a track that has never been on a calendar (played, current or upcoming) can be removed
    public void removeTrack(long trackId){
        requireSetupOrStep(4, "Removing a track");
        Track track = track(trackId);
        if(trackUsed(trackId))
            throw new IllegalArgumentException(track.getName() + " has been on a calendar, so it can't be removed");
        if(layoutsOf(trackId).size() > 1 && !track.isLayout())
            throw new IllegalArgumentException(track.getName() + " has other layouts; remove them or make them separate tracks first");
        tracks.remove(trackId);
    }

    public boolean trackUsed(long trackId){
        if(upcomingCalendars != null && upcomingCalendars.values().stream().anyMatch(c -> c.contains(trackId)))
            return true;
        return seasons.values().stream().anyMatch(s -> s.getCalendars().values().stream().anyMatch(c -> c.contains(trackId)));
    }

    // ---------------------------------------------------------------- organizations and teams

    public Organization addOrganization(String name, ManagementStyle style, long balance){
        requireSetupOrStep(4, "Adding an organization");
        Organization organization = new Organization(organizations.size(), name, OrganizationStatus.ACTIVE, upcomingYear(), 0, style, balance);
        organizations.put(organization.getId(), organization);
        return organization;
    }

    // Income or spending; the balance may go negative
    public void adjustBalance(long organizationId, long amount){
        organization(organizationId).adjustBalance(amount);
    }

    // One step per offseason; whether a cut happened and how many teams are left come from the world
    public void changeManagementStyle(long organizationId, ManagementStyle newStyle){
        requireStep(4, "Changing management style");
        Organization organization = organization(organizationId);
        int closed = lastClosedYear();
        boolean afterCut = cutThisOffseason(organizationId);
        boolean oneTeamLeft = activeTeamsOf(organizationId).size() == 1;
        organization.changeManagementStyle(newStyle, afterCut, oneTeamLeft, closed + 1);
    }

    // The user's starting grid, built before the first season
    public Team addStartingTeam(String name, long seriesId, long organizationId, Nationality nationality, double rating, TrackAdjustments trackAdjustments){
        requireSetup("Adding a starting team");
        Series target = series(seriesId);
        if(activeTeamsIn(seriesId).size() >= target.getMaxTeams())
            throw new IllegalStateException(target.getName() + " already has its maximum of " + target.getMaxTeams() + " teams");
        return createTeam(name, seriesId, organizationId, nationality, rating, trackAdjustments);
    }

    // Setup only, before any driver exists: removes a team added by mistake. If it was its
    // organization's only team, the organization goes too. Nothing refers to teams or
    // organizations yet, so the ones after are renumbered to keep IDs consecutive.
    public void removeStartingTeam(long teamId){
        requireSetup("Removing a team");
        requireNoDrivers();
        team(teamId);
        removeAndRenumber(Set.of(teamId), null);
    }

    // Setup only, before any driver exists: removes a series added by mistake, with its
    // teams (and any organization left without a team). A series that a lower tier of its
    // pyramid depends on can't go: remove the lower tier first. Series, teams and
    // organizations after it are renumbered, and any calendars already set follow.
    public void removeSeries(long seriesId){
        requireSetup("Removing a series");
        requireNoDrivers();
        Series target = series(seriesId);
        if(!target.isClass() && classGroup(seriesId).size() > 1)
            throw new IllegalStateException(target.getName() + " has classes; remove them first");
        boolean sameTierRemains = series.values().stream().anyMatch(x -> x.getId() != seriesId && x.getPyramidId() == target.getPyramidId() && x.getTier() == target.getTier());
        boolean lowerTierExists = series.values().stream().anyMatch(x -> x.getPyramidId() == target.getPyramidId() && x.getTier() == target.getTier() + 1);
        if(lowerTierExists && !sameTierRemains)
            throw new IllegalStateException(target.getName() + " has a tier below it in its pyramid; remove that tier's series first");
        Set<Long> doomed = new HashSet<>();
        for(Team t : teams.values())
            if(t.getSeriesId() == seriesId)
                doomed.add(t.getId());
        removeAndRenumber(doomed, seriesId);
    }

    private void requireNoDrivers(){
        if(!drivers.isEmpty())
            throw new IllegalStateException("The drivers are generated, so the teams are fixed until the first offseason");
    }

    // Drops the given teams (and series), drops organizations left without teams, and
    // renumbers what remains so IDs run from 0 without gaps
    private void removeAndRenumber(Set<Long> removedTeams, Long removedSeries){
        List<Team> kept = new ArrayList<>();
        for(Team t : teams.values())
            if(!removedTeams.contains(t.getId()))
                kept.add(t);
        Map<Long, Long> seriesIds = new HashMap<>();
        if(removedSeries != null){
            List<Series> keptSeries = new ArrayList<>();
            for(Series x : series.values())
                if(x.getId() != removedSeries)
                    keptSeries.add(x);
            series.clear();
            for(Series x : keptSeries){
                long newId = series.size();
                seriesIds.put(x.getId(), newId);
                Series copy = x;
                if(newId != x.getId()){
                    copy = new Series(newId, x.getName(), x.getPyramidId(), x.getTier(), x.getCarsPerTeam(), x.getMinTeams(), x.getMaxTeams(), x.getScoringSystemId(), x.getRaceLength());
                    copy.changeAbbreviation(x.getAbbreviation());
                    copy.changeStages(x.getStages());
                    copy.changeTyres(x.getTyres().orElse(null));
                    copy.changeElectric(x.isElectric());
                    copy.changeWomenOnly(x.isWomenOnly());
                    copy.changeSafetyCars(x.hasSafetyCars());
                    copy.changeSpec(x.getSpecShare().orElse(null));   // these two were lost before 2.0
                    copy.changeSpecLock(x.isSpecLocked());
                    copy.changeDiscipline(x.getDiscipline());
                    copy.changeDriversPerCar(x.getDriversPerCar());
                    copy.changePlayoffs(x.getPlayoffs().orElse(null));
                    x.getClassName().ifPresent(copy::nameClass);
                }
                series.put(newId, copy);
            }
            for(Series x : series.values())   // classes follow their host's new ID
                if(x.isClass())
                    x.makeClassOf(seriesIds.get(x.getHostSeriesId().get()), x.getClassName().get(), x.getPaceOffset());
            for(Series x : series.values())   // a host left without classes drops its class name
                if(!x.isClass() && x.getClassName().isPresent() && series.values().stream().noneMatch(c -> c.getHostSeriesId().filter(h -> h == x.getId()).isPresent()))
                    x.clearClassName();
            if(upcomingCalendars != null){
                Map<Long, List<Long>> calendars = new LinkedHashMap<>();
                upcomingCalendars.forEach((id, tracks) -> { if(seriesIds.containsKey(id)) calendars.put(seriesIds.get(id), tracks); });
                upcomingCalendars = calendars.isEmpty() ? null : Collections.unmodifiableMap(calendars);
                Map<Long, Map<Integer, RaceLength>> lengths = new LinkedHashMap<>();
                upcomingRaceLengths.forEach((id, rounds) -> { if(seriesIds.containsKey(id)) lengths.put(seriesIds.get(id), rounds); });
                upcomingRaceLengths = upcomingCalendars == null ? Map.of() : Collections.unmodifiableMap(lengths);
                Map<Long, List<Integer>> weekendsKept = new LinkedHashMap<>();
                upcomingWeekends.forEach((id, list) -> { if(seriesIds.containsKey(id)) weekendsKept.put(seriesIds.get(id), list); });
                upcomingWeekends = upcomingCalendars == null ? Map.of() : Collections.unmodifiableMap(weekendsKept);
                Map<Long, List<Integer>> weeksKept = new LinkedHashMap<>();
                upcomingWeeks.forEach((id, list) -> { if(seriesIds.containsKey(id)) weeksKept.put(seriesIds.get(id), list); });
                upcomingWeeks = upcomingCalendars == null ? Map.of() : Collections.unmodifiableMap(weeksKept);
                Map<Long, Map<Integer, RaceFormat>> formatsKept = new LinkedHashMap<>();
                upcomingFormats.forEach((id, rounds) -> { if(seriesIds.containsKey(id)) formatsKept.put(seriesIds.get(id), rounds); });
                upcomingFormats = upcomingCalendars == null ? Map.of() : Collections.unmodifiableMap(formatsKept);
            }
        }
        else
            for(Series x : series.values())
                seriesIds.put(x.getId(), x.getId());
        Set<Long> owners = new HashSet<>();
        for(Team t : kept)
            owners.add(t.getOrganizationId());
        List<Organization> orgs = new ArrayList<>();
        for(Organization o : organizations.values())
            if(owners.contains(o.getId()) || teams.values().stream().noneMatch(t -> t.getOrganizationId() == o.getId()))
                orgs.add(o);   // keep organizations that own a remaining team, or never owned any
        Map<Long, Long> orgIds = new HashMap<>();
        this.owners.beforeRemoval(orgs);
        organizations.clear();
        for(Organization o : orgs){
            long newId = organizations.size();
            orgIds.put(o.getId(), newId);
            Organization copy = o;
            if(newId != o.getId()){
                copy = new Organization(newId, o.getName(), o.getStatus(), o.getFoundedSeason(), o.getInactiveSeason(), o.getManagementStyle(), o.getBalance());
                copy.restoreLastStyleChangeSeason(o.getLastStyleChangeSeason());
            }
            organizations.put(newId, copy);
        }
        this.owners.renumber(orgIds);   // the player's, if they've founded theirs
        teams.clear();
        for(Team t : kept){
            long newId = teams.size();
            long newOrg = orgIds.get(t.getOrganizationId());
            long newSeries = seriesIds.get(t.getSeriesId());
            Team copy = newId == t.getId() && newOrg == t.getOrganizationId() && newSeries == t.getSeriesId() ? t
                : new Team(t.getName(), newId, newSeries, newOrg, t.getStatus(), t.getNationality(), t.getFirstSeason(), t.getFoldedSeason(), t.getRating(), t.getTrackAdjustments());
            if(copy != t)
                copy.changeCar(t.getCarParts(), null);   // powertrains come once the teams are final
            teams.put(newId, copy);
        }
    }

    // ---------------------------------------------------------------- reserve rules

    // A team may have as its reserve a driver racing for another team unless that team is in
    // the same series under a different organization, or in a more prestigious series at the
    // same tier (an F1 team may take an IndyCar driver, not the other way round)
    public boolean reserveAllowed(long reserveTeamId, long raceTeamId){
        Team reserveTeam = team(reserveTeamId);
        Team raceTeam = team(raceTeamId);
        if(reserveTeamId == raceTeamId)
            return false;   // a team's own race driver isn't also its reserve (a reserve promoted to its race seat stops being one)
        Series reserveSeries = series(reserveTeam.getSeriesId());
        Series raceSeries = series(raceTeam.getSeriesId());
        if(hostOf(reserveSeries.getId()).getId() == hostOf(raceSeries.getId()).getId())   // classes count as one series
            return reserveTeam.getOrganizationId() == raceTeam.getOrganizationId();
        if(reserveSeries.getTier() == raceSeries.getTier())
            return pyramid(raceSeries.getPyramidId()).getPrestige() <= pyramid(reserveSeries.getPyramidId()).getPrestige();
        return true;
    }

    // True if a race seat at this team fits every reserve deal the driver has at that point
    // (a reserve deal with the same team is fine: signing the race seat ends it)
    public boolean reserveDealsAllow(long driverId, long raceTeamId, int season, int round){
        return reserveContractOf(driverId, season, round).map(c -> c.getTeamId() == raceTeamId || reserveAllowed(c.getTeamId(), raceTeamId)).orElse(true);
    }

    private String reserveRuleMessage(long driverId, long reserveTeamId, long raceTeamId){
        Team reserveTeam = team(reserveTeamId);
        Team raceTeam = team(raceTeamId);
        if(reserveTeamId == raceTeamId)
            return "Driver " + driverId + " races for " + raceTeam.getName() + ", so can't also be its reserve";
        return hostOf(reserveTeam.getSeriesId()).getId() == hostOf(raceTeam.getSeriesId()).getId()   // classes count as one series
            ? "Driver " + driverId + " can't be " + reserveTeam.getName() + "'s reserve while racing for " + raceTeam.getName() + ": same series, different organization"
            : "Driver " + driverId + " can't be " + reserveTeam.getName() + "'s reserve while racing in the more prestigious " + series(raceTeam.getSeriesId()).getName();
    }

    // Can this driver stand in for the team this round? Not retired, barred, medically absent
    // or already racing for it. A driver whose own team races this round can only be called
    // up by a team in the same organization. As a reserve, the reserve deal must also meet the
    // reserve rules (deals from before the rules existed are never used).
    public boolean canStandIn(long driverId, long teamId, int season, int round, boolean asReserve){
        Team team = team(teamId);
        Driver driver = driver(driverId);
        if(driver.getStatus() == DriverStatus.RETIRED || isBarred(driverId, team.getSeriesId()))
            return false;
        if(!mayRaceIn(driverId, team.getSeriesId()))
            return false;   // 1.3.1: a stand-in must be someone who could race there (no going back to karts, no dropping down)
        if(raceDriversOf(teamId, season, round).contains(driverId))
            return false;
        if(absenceCovering(driverId, season, round).filter(a -> a.getReason().isMedical() || a.getReason() == AbsenceReason.RESTED).isPresent())
            return false;
        Optional<SeatContract> raceSeat = raceContractOf(driverId, season, round);
        if(raceSeat.isPresent()){
            Team own = team(raceSeat.get().getTeamId());
            boolean ownRaces = season(season).trackFor(own.getSeriesId(), round).isPresent();
            if(ownRaces && own.getOrganizationId() != team.getOrganizationId())
                return false;
            if(asReserve && !reserveAllowed(teamId, own.getId()))
                return false;
        }
        return true;
    }

    // Offseason event: a series below its minimum must gain a team
    public Team addRequiredTeam(String name, long seriesId, long organizationId, Nationality nationality, double rating, TrackAdjustments trackAdjustments){
        requireStep(4, "Adding a required team");
        Series target = series(seriesId);
        PlannedTeam planned = requirePlanned(target, PlannedTeam.Kind.REQUIRED);
        if(activeTeamsIn(seriesId).size() >= target.getMinTeams())
            throw new IllegalStateException(target.getName() + " already has its minimum of " + target.getMinTeams() + " teams");
        Team team = createTeam(name, seriesId, organizationId, nationality, rating, trackAdjustments);
        newTeamPlan.remove(planned);
        return team;
    }

    // Offseason event: a successful expansion roll for a series at or above its
    // minimum and below its maximum, limited per series per offseason
    public Team addExpansionTeam(String name, long seriesId, long organizationId, Nationality nationality, double rating, TrackAdjustments trackAdjustments){
        requireStep(4, "Adding an expansion team");
        Series target = series(seriesId);
        PlannedTeam planned = requirePlanned(target, PlannedTeam.Kind.EXPANSION);
        int active = activeTeamsIn(seriesId).size();
        if(active < target.getMinTeams())
            throw new IllegalStateException(target.getName() + " is below its minimum; it needs required teams first");
        if(active >= target.getMaxTeams())
            throw new IllegalStateException(target.getName() + " already has its maximum of " + target.getMaxTeams() + " teams");
        if(expansionsThisOffseason(target) >= rules.universe().maxExpansionsPerSeries())
            throw new IllegalStateException(target.getName() + " has already expanded this offseason");
        Team team = createTeam(name, seriesId, organizationId, nationality, rating, trackAdjustments);
        newTeamPlan.remove(planned);
        return team;
    }

    // Step 4, once per offseason, after folds and the user's additions: every series
    // below its minimum must gain teams up to it; each series at or above its minimum
    // and below its maximum rolls for an expansion team. New teams can only be founded
    // from this plan, and the offseason can't move on until all are founded.
    public List<PlannedTeam> planNewTeams(DiceRoller dice){
        requireStep(4, "Planning new teams");
        if(dice == null)
            throw new IllegalArgumentException("Dice roller must not be null");
        if(newTeamPlan != null)
            throw new IllegalStateException("New teams have already been planned this offseason");
        List<PlannedTeam> plan = new ArrayList<>();
        for(Series s : series.values()){
            int active = activeTeamsIn(s.getId()).size();
            if(active < s.getMinTeams())
                for(int i = active; i < s.getMinTeams(); i++)
                    plan.add(new PlannedTeam(s.getId(), PlannedTeam.Kind.REQUIRED));
            else if(player == null){   // 2.0: in Organization mode the teams there vote on who joins (VoteEngine)
                // 1.2: each open place rolls on its own, up to the per-series limit
                int added = Math.max(0, expansionsThisOffseason(s));   // 2.0: a team the player founded counts
                for(int open = active; open < s.getMaxTeams() && added < rules.universe().maxExpansionsPerSeries(); open++)
                    if(dice.chance(rules.universe().expansionChance())){
                        plan.add(new PlannedTeam(s.getId(), PlannedTeam.Kind.EXPANSION));
                        added++;
                    }
            }
        }
        newTeamPlan = new ArrayList<>(plan);
        return List.copyOf(plan);
    }

    // True once this offseason's new teams have been planned (step 4 only)
    public boolean newTeamsPlanned(){
        return offseasonStep() == 4 && newTeamPlan != null;
    }

    // Planned teams not yet founded (step 4 only)
    public List<PlannedTeam> pendingNewTeams(){
        return newTeamsPlanned() ? List.copyOf(newTeamPlan) : List.of();
    }

    private PlannedTeam requirePlanned(Series target, PlannedTeam.Kind kind){
        if(newTeamPlan == null)
            throw new IllegalStateException("New teams must be planned first");
        PlannedTeam planned = new PlannedTeam(target.getId(), kind);
        if(!newTeamPlan.contains(planned))
            throw new IllegalStateException("No " + kind.name().toLowerCase() + " team is planned for " + target.getName());
        return planned;
    }

    // New teams this offseason beyond those needed to reach the minimum. Folds
    // happen before new teams join (see foldTeam), so the count before this
    // offseason's additions is the active count minus the new teams.
    private int expansionsThisOffseason(Series target){
        int upcoming = upcomingYear();
        List<Team> active = activeTeamsIn(target.getId());
        int founded = (int) active.stream().filter(t -> t.getFirstSeason() == upcoming).count();
        int required = Math.max(0, target.getMinTeams() - (active.size() - founded));
        return founded - required;
    }

    private Team createTeam(String name, long seriesId, long organizationId, Nationality nationality, double rating, TrackAdjustments trackAdjustments){
        Organization owner = organization(organizationId);
        if(!owner.isActive())
            throw new IllegalStateException("Organization " + organizationId + " is inactive");
        Team team = new Team(name, teams.size(), seriesId, organizationId, TeamStatus.ACTIVE, nationality, upcomingYear(), 0, rating, trackAdjustments);
        buildCar(team);
        teams.put(team.getId(), team);
        return team;
    }

    // 2.0: parts for a team known only by its rating and specialties; the rating stays as it is
    private void buildCar(Team team){
        double center = rules.progression().teamCenter();
        team.changeCar(rules.car().partsFor(team.getRating(), team.getTrackAdjustments(), center, center), null);
        refreshCar(team);
    }

    // Offseason cut or fold over money. The team's contracts for coming seasons end, and an
    // organization left without active teams becomes inactive, which ends its academy.
    public void foldTeam(long teamId){
        requireStep(4, "Folding a team");
        Team team = activeTeam(teamId);
        int closed = lastClosedYear();
        Organization owner = organization(team.getOrganizationId());
        if(owner.getBalance() >= -organizationDebtThreshold(owner.getId()))
            throw new IllegalStateException("Organization " + owner.getId() + " is within its debt threshold, so it keeps its teams");
        if(cutThisOffseason(owner.getId()))
            throw new IllegalStateException("Organization " + owner.getId() + " has already cut a team this offseason");
        if(newTeamPlan != null)
            throw new IllegalStateException("Teams must fold before new teams are planned this offseason");
        team.foldTeam(closed);
        afterFold(team, owner);
    }

    // ---------------------------------------------------------------- selling teams (2.1)

    // Every team sold, oldest first
    public List<TeamSale> getTeamSales(){
        return teams.values().stream().flatMap(t -> t.getSales().stream()).sorted(Comparator.comparingInt(TeamSale::season).thenComparingLong(TeamSale::teamId)).toList();
    }

    // Why a team can't change hands this offseason, whoever owns it; empty when it can.
    // evenLast: an organization may sell its only team too, and closes
    public Optional<String> whyNotSellTeam(long teamId){
        return whyNotSellTeam(teamId, false);
    }
    public Optional<String> whyNotSellTeam(long teamId, boolean evenLast){
        Team team = team(teamId);
        if(phase() != Phase.OFFSEASON || (offseasonStep != 3 && offseasonStep != 4) || newTeamPlan != null)
            return Optional.of("Teams are sold in the offseason, before new teams join");
        if(team.getStatus() != TeamStatus.ACTIVE)
            return Optional.of(team.getName() + " has folded");
        if(!evenLast && activeTeamsOf(team.getOrganizationId()).size() < 2)
            return Optional.of(team.getName() + " is " + organization(team.getOrganizationId()).getName() + "'s only team");
        int since = team.getSales().isEmpty() ? team.getFirstSeason() : team.getSales().get(team.getSales().size() - 1).season(), least = rules.teamSales().minSeasons();
        if(upcomingYear() - since < least)
            return Optional.of(team.getName() + " hasn't raced " + least + (least == 1 ? " season" : " seasons") + " for " + organization(team.getOrganizationId()).getName() + " yet");
        return Optional.empty();
    }

    // The buyer takes over the team as it is, drivers and all, under a new name. What it did before
    // stays with its old name and its old owner. An organization that sells its only team closes, and
    // its owner keeps the money; the price has to cover any debt.
    public TeamSale sellTeam(long teamId, long toOrganizationId, long price, String newName){
        Optional<String> why = whyNotSellTeam(teamId, true);
        if(why.isPresent())
            throw new IllegalStateException(why.get());
        Team team = team(teamId);
        Organization from = organization(team.getOrganizationId()), to = organization(toOrganizationId);
        if(!to.isActive())
            throw new IllegalStateException(to.getName() + " is inactive");
        if(newName == null || newName.isBlank())
            throw new IllegalArgumentException("A team that changes hands needs a new name");
        boolean last = activeTeamsOf(from.getId()).size() == 1;
        if(last && isPlayers(from.getId()))
            throw new IllegalStateException(team.getName() + " is your only team: sell the organization instead");
        if(last && from.getBalance() + price < 0)
            throw new IllegalStateException("The price has to pay off " + from.getName() + "'s debt");
        TeamSale sale = new TeamSale(upcomingYear(), teamId, from.getId(), toOrganizationId, price);
        if(to.getBalance() < price)
            throw new IllegalStateException(to.getName() + " can't afford " + team.getName());
        if(newName.strip().equalsIgnoreCase(team.getName(lastClosedYear())))
            throw new IllegalArgumentException("A team that changes hands needs a new name");
        if(!newName.strip().equals(team.getName()))
            team.rename(newName, lastClosedYear());
        team.sold(sale);
        to.adjustBalance(-price);
        from.adjustBalance(price);
        if(last){
            owners.cashOut(from.getId());
            closeOrganization(from);
        }
        return sale;
    }

    // 2.1: a team the player bought this offseason may race under another flag, until the season
    // starts; earlier seasons keep the flag it had then
    public void changeTeamNationality(long teamId, Nationality nationality){
        Optional<String> why = whyNotChangeTeamNationality(teamId);
        if(why.isPresent())
            throw new IllegalStateException(why.get());
        activeTeam(teamId).changeNationality(nationality, lastClosedYear());
    }
    public Optional<String> whyNotChangeTeamNationality(long teamId){
        Team team = team(teamId);
        if(phase() != Phase.OFFSEASON)
            return Optional.of("A team's nationality can only change in the offseason it was bought");
        if(!isPlayers(team.getOrganizationId()))
            return Optional.of(team.getName() + " isn't yours");
        if(!boughtThisOffseason(team))
            return Optional.of("Only a team you bought this offseason can change its nationality");
        return Optional.empty();
    }
    // 2.1: a computer organization flies the flag that goes with the name it gave a team it just bought
    public void flagBoughtTeam(long teamId, Nationality nationality){
        Team team = team(teamId);
        if(isPlayers(team.getOrganizationId()))
            throw new IllegalStateException("The player chooses their own team's nationality");
        if(phase() != Phase.OFFSEASON || !boughtThisOffseason(team))
            throw new IllegalStateException(team.getName() + " wasn't bought this offseason");
        activeTeam(teamId).changeNationality(nationality, lastClosedYear());
    }
    private boolean boughtThisOffseason(Team team){
        List<TeamSale> sales = team.getSales();
        return !sales.isEmpty() && sales.get(sales.size() - 1).season() == upcomingYear() && sales.get(sales.size() - 1).toOrganizationId() == team.getOrganizationId();
    }

    // True if the organization cut a team over money this offseason (shutdowns don't count)
    public boolean cutThisOffseason(long organizationId){
        int closed = lastClosedYear();
        return teamsOf(organizationId).stream().anyMatch(t -> t.getStatus() == TeamStatus.FOLDED && t.getFoldedSeason() == closed && !t.isShutDown());
    }

    // The commissioner shuts a team down at step 4 before new teams are planned, whatever
    // its money; otherwise as a fold. A series left short gets a required team as usual.
    public void shutDownTeam(long teamId){
        requireStep(4, "Shutting down a team");
        Team team = activeTeam(teamId);
        if(team.getFirstSeason() > lastClosedYear())
            throw new IllegalStateException(team.getName() + " hasn't raced yet");
        if(newTeamPlan != null)
            throw new IllegalStateException("Teams must be shut down before new teams are planned this offseason");
        team.shutDown(lastClosedYear());
        afterFold(team, organization(team.getOrganizationId()));
    }

    // Shuts down every team of an organization, which then becomes inactive and closes its academy
    public void shutDownOrganization(long organizationId){
        requireStep(4, "Shutting down an organization");
        Organization organization = organization(organizationId);
        if(!organization.isActive())
            throw new IllegalStateException(organization.getName() + " is already inactive");
        if(newTeamPlan != null)
            throw new IllegalStateException("Organizations must be shut down before new teams are planned this offseason");
        List<Team> active = activeTeamsOf(organizationId);
        if(active.stream().anyMatch(t -> t.getFirstSeason() > lastClosedYear()))
            throw new IllegalStateException(organization.getName() + " has a team that hasn't raced yet");
        for(Team team : active)
            team.shutDown(lastClosedYear());
        for(Team team : active)
            afterFold(team, organization);
        if(organization.isActive())
            closeOrganization(organization);
    }

    private void afterFold(Team team, Organization owner){
        int upcoming = lastClosedYear() + 1;
        long teamId = team.getId();
        for(SeatContract contract : contractsOfTeam(teamId))
            if(!contract.isTerminated() && contract.getEndSeason() >= upcoming){
                contract.terminate(upcoming, 0, ContractEndReason.TEAM_FOLDED);
                refreshStatus(driver(contract.getDriverId()));
            }
        if(owner.isActive() && activeTeamsOf(owner.getId()).isEmpty())
            closeOrganization(owner);
    }

    private void closeOrganization(Organization owner){
        int closed = lastClosedYear();
        owners.organizationClosed(owner.getId(), closed);
        owner.deactivate(closed);
        for(AcademyContract place : academyContracts.values())
            if(place.getOrganizationId() == owner.getId() && !place.hasExited())
                place.exit(Math.max(closed, place.getJoinedSeason()), AcademyExitReason.ORGANIZATION_INACTIVE);
    }

    // ---------------------------------------------------------------- drivers

    // New drivers (the starting field or rookies) debut in the upcoming season as free agents
    public Driver addDriver(String name, int yearOfBirth, Nationality nationality, Gender gender, double rating, TrackAdjustments trackAdjustments, boolean prodigy){
        int step = offseasonStep();   // 1.3: the user's own drivers also at the additions and calendars pauses
        requireSetupOrStep(step == 4 || step == 5 || step == 10 ? step : 8, "Adding a driver");   // 2.1: the market brings in women a women-only series is short of
        Driver driver = new Driver(name, drivers.size(), yearOfBirth, nationality, gender, DriverStatus.FREE_AGENT, rating, upcomingYear(), 0, trackAdjustments, prodigy);
        driver.changeCode(Labels.driverCode(name, activeDriverCodes(-1)));
        drivers.put(driver.getId(), driver);
        return driver;
    }

    // ---------------------------------------------------------------- labels (cosmetic; editable at any time)

    // Three letters, unique among drivers who haven't retired
    public void changeDriverCode(long driverId, String code){
        Driver driver = driver(driverId);
        if(!Labels.isDriverCode(code))
            throw new IllegalArgumentException("A driver code is three letters, A to Z");
        if(activeDriverCodes(driverId).contains(code))
            throw new IllegalArgumentException("Another active driver already uses " + code);
        driver.changeCode(code);
    }

    public void changeSeriesAbbreviation(long seriesId, String abbreviation){
        Series target = series(seriesId);
        if(seriesAbbreviations(seriesId).contains(abbreviation))
            throw new IllegalArgumentException("Another series already uses " + abbreviation);
        target.changeAbbreviation(abbreviation);
    }

    public void changePyramidAbbreviation(long pyramidId, String abbreviation){
        Pyramid target = pyramid(pyramidId);
        if(pyramidAbbreviations(pyramidId).contains(abbreviation))
            throw new IllegalArgumentException("Another pyramid already uses " + abbreviation);
        target.changeAbbreviation(abbreviation);
    }

    private java.util.Set<String> activeDriverCodes(long except){
        java.util.Set<String> codes = new java.util.HashSet<>();
        for(Driver d : drivers.values())
            if(d.getId() != except && d.getStatus() != DriverStatus.RETIRED)
                codes.add(d.getCode());
        return codes;
    }
    private java.util.Set<String> seriesAbbreviations(long except){
        java.util.Set<String> taken = new java.util.HashSet<>();
        for(Series s : series.values())
            if(s.getId() != except)
                taken.add(s.getAbbreviation());
        return taken;
    }
    private java.util.Set<String> pyramidAbbreviations(long except){
        java.util.Set<String> taken = new java.util.HashSet<>();
        for(Pyramid p : pyramids.values())
            if(p.getID() != except)
                taken.add(p.getAbbreviation());
        return taken;
    }

    // ---------------------------------------------------------------- car numbers

    // The series a driver's race contract puts them in at the signing point (see signingYear)
    private Optional<Long> seriesAtSigning(long driverId){
        return raceContractOf(driverId, signingYear(), signingRound()).map(c -> team(c.getTeamId()).getSeriesId());
    }

    // Numbers a driver may take in their series: 1 for the series' defending champion (tier 1
    // only; a champion who moves to another series races under their own number); their
    // own number if it's free there; otherwise any free number from 2 to 99 (to 999 when those
    // aren't enough, see highestCarNumber). Numbers are
    // given before the season starts (during setup or in step 12), or with a mid-season signing.
    public List<Integer> allowedCarNumbers(long driverId){
        Driver driver = activeDriver(driverId);
        if(phase() == Phase.OFFSEASON)
            requireStep(12, "Choosing car numbers");
        int year = signingYear();
        long seriesId = seriesAtSigning(driverId).orElseThrow(() -> new IllegalArgumentException("Driver " + driverId + " has no race seat to number"));
        if(carNumber(driverId, seriesId, year).isPresent())
            throw new IllegalStateException("Driver " + driverId + " already has a number in " + series(seriesId).getName() + " for " + year);
        java.util.Set<Integer> taken = numbersTaken(seriesId, year);
        List<Integer> allowed = new ArrayList<>();
        if(isDefendingChampion(driver.getId(), seriesId) && !taken.contains(1))
            allowed.add(1);
        OptionalInt own = personalNumber(driverId);
        int highest = highestCarNumber(seriesId);
        if(own.isPresent() && own.getAsInt() <= highest && !taken.contains(own.getAsInt()))   // 1.3.1: no #977 in a series that stops at 99
            allowed.add(own.getAsInt());
        else
            for(int number = 2; number <= highest; number++)
                if(!taken.contains(number))
                    allowed.add(number);
        return List.copyOf(allowed);
    }

    // 1.3.1: 99, or 999 when the series and its classes (which share their numbers) have more
    // cars than 2-99 can number, or have used them all this season: a driver who leaves
    // mid-season keeps theirs, so replacements can need more numbers than there are cars
    public int highestCarNumber(long seriesId){
        int cars = classGroup(seriesId).stream().mapToInt(s -> activeTeamsIn(s.getId()).size() * s.getCarsPerTeam()).sum();
        int usual = CarNumber.USUAL_MAX - 1;
        boolean usedUp = numbersTaken(seriesId, signingYear()).stream().filter(n -> n >= 2 && n <= CarNumber.USUAL_MAX).count() >= usual;
        return cars > usual || usedUp ? CarNumber.MAX_NUMBER : CarNumber.USUAL_MAX;
    }

    public CarNumber assignCarNumber(long driverId, int number){
        if(!allowedCarNumbers(driverId).contains(number))
            throw new IllegalArgumentException("Driver " + driverId + " can't take number " + number + "; allowed: " + summarize(allowedCarNumbers(driverId)));
        CarNumber carNumber = new CarNumber(carNumbers.size(), signingYear(), seriesAtSigning(driverId).get(), driverId, number);
        carNumbers.put(carNumber.getId(), carNumber);
        return carNumber;
    }

    private static String summarize(List<Integer> numbers){
        return numbers.size() <= 3 ? numbers.toString() : numbers.subList(0, 3) + " and " + (numbers.size() - 3) + " more";
    }

    // Drivers whose race seat at the signing point has no number yet, in ID order
    public List<Long> driversNeedingCarNumbers(){
        if(phase() == Phase.OFFSEASON && offseasonStep != 12)
            return List.of();
        if(phase() == Phase.IN_SEASON && completedRounds() >= latestSeason().roundCount())
            return List.of();   // every round has run; nobody signs until the season closes
        int year = signingYear();
        int round = signingRound();
        List<Long> needing = new ArrayList<>();
        for(Driver driver : drivers.values()){
            Optional<SeatContract> seat = raceContractOf(driver.getId(), year, round);
            if(seat.isPresent() && team(seat.get().getTeamId()).getStatus() == TeamStatus.ACTIVE
                    && carNumber(driver.getId(), team(seat.get().getTeamId()).getSeriesId(), year).isEmpty()
                    && leadsACar(driver.getId(), seat.get().getTeamId(), year, round))
                needing.add(driver.getId());
        }
        return needing;
    }

    // Shared cars carry one number, held by the first driver of each crew (contract order);
    // with one driver per car, everyone leads their own
    private boolean leadsACar(long driverId, long teamId, int year, int round){
        int perCar = series(team(teamId).getSeriesId()).getDriversPerCar();
        if(perCar == 1)
            return true;
        int index = raceDriversOf(teamId, year, round).indexOf(driverId);
        return index >= 0 && index % perCar == 0;
    }

    public Optional<CarNumber> carNumber(long driverId, long seriesId, int season){
        for(CarNumber n : carNumbers.values())
            if(n.getDriverId() == driverId && n.getSeriesId() == seriesId && n.getSeason() == season)
                return Optional.of(n);
        return Optional.empty();
    }

    // Numbers given out in a season in a series and its classes (unique across them)
    private java.util.Set<Integer> numbersTaken(long seriesId, int season){
        java.util.Set<Long> group = new java.util.HashSet<>();
        classGroup(seriesId).forEach(s -> group.add(s.getId()));
        java.util.Set<Integer> taken = new java.util.HashSet<>();
        for(CarNumber n : carNumbers.values())
            if(n.getSeason() == season && group.contains(n.getSeriesId()))
                taken.add(n.getNumber());
        return taken;
    }

    // The driver's latest number other than 1
    public OptionalInt personalNumber(long driverId){
        OptionalInt own = OptionalInt.empty();
        for(CarNumber n : carNumbers.values())
            if(n.getDriverId() == driverId && n.getNumber() != 1)
                own = OptionalInt.of(n.getNumber());
        return own;
    }

    // Champion of a tier-1 series in the last closed season
    public boolean isDefendingChampion(long driverId){
        for(Season s : seasons.values())
            if(s.isClosed() && s.getYear() == lastClosedYearOrZero())
                for(long seriesId : s.getCalendars().keySet())
                    if(series(seriesId).isTopTier() && s.finalStandings(seriesId).get().isDriverChampion(driverId))
                        return true;
        return false;
    }

    // Champion of this tier-1 series in the last closed season
    public boolean isDefendingChampion(long driverId, long seriesId){
        if(!series(seriesId).isTopTier())
            return false;
        int year = lastClosedYearOrZero();
        for(Season s : seasons.values())
            if(s.isClosed() && s.getYear() == year && s.getCalendars().containsKey(seriesId))
                return s.finalStandings(seriesId).get().isDriverChampion(driverId);
        return false;
    }

    private int lastClosedYearOrZero(){
        for(long id = seasons.size() - 1; id >= 0; id--)
            if(seasons.get(id).isClosed())
                return seasons.get(id).getYear();
        return 0;
    }

    // The number on each car in a round's lineup: a contracted driver's own number; a
    // stand-in's own number if no one in the series has it this season, else the number
    // of the driver whose car they took; empty for an empty seat
    public List<OptionalInt> lineupNumbers(long teamId, int season, int round){
        Lineup lineup = lineupOf(teamId, season, round).orElseThrow(() -> new IllegalArgumentException("Team " + teamId + " has no lineup for round " + round));
        long seriesId = team(teamId).getSeriesId();
        java.util.Set<Integer> taken = numbersTaken(seriesId, season);
        List<Long> contracted = raceDriversOf(teamId, season, round);
        List<OptionalLong> seats = lineup.getSeats();
        int perCar = series(seriesId).getDriversPerCar();
        if(perCar > 1){
            // A shared car's number: the one its crew holds, else its first driver's own if free
            List<OptionalInt> shared = new ArrayList<>();
            int teamSeats = series(seriesId).seatsPerTeam();
            for(int first = 0; first < teamSeats; first += perCar){
                OptionalInt number = OptionalInt.empty();
                for(int i = first; i < Math.min(first + perCar, seats.size()) && number.isEmpty(); i++)
                    if(seats.get(i).isPresent())
                        number = carNumber(seats.get(i).getAsLong(), seriesId, season).map(n -> OptionalInt.of(n.getNumber())).orElse(OptionalInt.empty());
                for(int i = first; i < Math.min(first + perCar, contracted.size()) && number.isEmpty(); i++)
                    number = carNumber(contracted.get(i), seriesId, season).map(n -> OptionalInt.of(n.getNumber())).orElse(OptionalInt.empty());
                for(int i = first; i < Math.min(first + perCar, seats.size()); i++)
                    shared.add(seats.get(i).isPresent() ? number : OptionalInt.empty());
            }
            for(int i = teamSeats; i < seats.size(); i++)   // an endurance driver races in the first car
                shared.add(seats.get(i).isPresent() && !shared.isEmpty() ? shared.get(0).isPresent() ? shared.get(0) : OptionalInt.empty() : OptionalInt.empty());
            return shared;
        }
        List<OptionalInt> numbers = new ArrayList<>();
        for(int i = 0; i < seats.size(); i++){
            if(seats.get(i).isEmpty()){
                numbers.add(OptionalInt.empty());
                continue;
            }
            long driverId = seats.get(i).getAsLong();
            Optional<CarNumber> mine = carNumber(driverId, seriesId, season);
            if(mine.isPresent()){
                numbers.add(OptionalInt.of(mine.get().getNumber()));
                continue;
            }
            OptionalInt own = personalNumber(driverId);
            if(own.isPresent() && !taken.contains(own.getAsInt()))
                numbers.add(own);
            else if(i < contracted.size() && carNumber(contracted.get(i), seriesId, season).isPresent())
                numbers.add(OptionalInt.of(carNumber(contracted.get(i), seriesId, season).get().getNumber()));
            else
                numbers.add(OptionalInt.empty());
        }
        return numbers;
    }

    public Collection<CarNumber> carNumbers(){
        return Collections.unmodifiableCollection(carNumbers.values());
    }

    public void changeDriverRating(long driverId, double rating){
        requireStep(2, "Changing a driver rating");
        activeDriver(driverId).changeRating(rating);
    }

    // Retires a driver after the season just played; their contracts and academy place end
    public void retireDriver(long driverId){
        requireStep(3, "Retiring a driver");
        Driver driver = activeDriver(driverId);
        int closed = lastClosedYear();
        driver.retireDriver(closed);
        for(SeatContract contract : contractsOfDriver(driverId))
            if(!contract.isTerminated() && contract.getEndSeason() > closed)
                contract.terminate(closed + 1, 0, ContractEndReason.RETIRED);
        for(AcademyContract place : academyContracts.values())
            if(place.getDriverId() == driverId && !place.hasExited())
                place.exit(Math.max(closed, place.getJoinedSeason()), AcademyExitReason.RETIRED);
    }

    // ---------------------------------------------------------------- contracts

    // Between seasons a contract starts in round 1 of the upcoming season; during a
    // season it starts with the next round (a permanent mid-season replacement).
    public SeatContract addSeatContract(long driverId, long teamId, ContractType type, int endSeason, List<Long> salaries,
                                        boolean payDriver, boolean releaseClause, Optional<SeatContract.Subsidy> subsidy){
        int startSeason;
        int startRound;
        if(phase() == Phase.IN_SEASON){
            startRound = requireRacingRound("Signing a contract");
            startSeason = latestSeason().getYear();
        }
        else{
            startSeason = upcomingYear();
            startRound = 1;
        }
        activeDriver(driverId);
        Team team = activeTeam(teamId);
        requireOpenTo(driverId, team.getSeriesId());
        Optional<Series> other = type == ContractType.RACE ? otherDiscipline(driverId, team.getSeriesId()) : Optional.empty();   // 1.3
        if(other.isPresent())
            throw new IllegalArgumentException("Driver " + driverId + " has raced " + discipline(other.get().getId()).getDisplayName().toLowerCase() + "s in " + other.get().getName()
                + ", so can't race " + discipline(team.getSeriesId()).getDisplayName().toLowerCase() + "s in " + series(team.getSeriesId()).getName());
        Optional<SeatContract> promotedFrom = Optional.empty();
        if(phase() == Phase.IN_SEASON){
            if(type != ContractType.RACE)
                throw new IllegalArgumentException("Reserves sign between seasons");
            Optional<Replacements> allowed = replacementCandidates(teamId);
            if(allowed.isEmpty())
                throw new IllegalArgumentException("Nobody is available to fill a seat at team " + teamId);
            if(!allowed.get().drivers().contains(driverId))
                throw new IllegalArgumentException("Team " + teamId + " must sign from its " + allowed.get().source().name().toLowerCase().replace('_', ' ')
                    + " options first: driver(s) " + allowed.get().drivers());
            promotedFrom = raceContractOf(driverId, startSeason, startRound);
        }
        else if(phase() == Phase.OFFSEASON){
            if(offseasonStep == 7){
                int closed = lastClosedYear();
                boolean reSigning = contractsOfDriver(driverId).stream().anyMatch(c -> c.getTeamId() == teamId && c.getType() == type
                    && overlaps(point(closed, 1), point(closed, Integer.MAX_VALUE), startOf(c), endOf(c)));
                if(!reSigning)
                    throw new IllegalArgumentException("Step 7 only re-signs drivers with the team they had a " + (type == null ? "" : type.getDisplayName().toLowerCase() + " ") + "contract with last season");
            }
            else if(type == ContractType.RACE){
                requireStep(10, "Signing a race contract");
                checkInjuredSigning(driverId, team);
                checkMove(driverId, team);
            }
            else
                requireStep(11, type == ContractType.ENDURANCE ? "Signing an endurance seat" : "Signing a reserve contract");
        }
        SeatContract contract = new SeatContract(seatContracts.size(), driverId, teamId, type, startSeason, startRound, endSeason, salaries, payDriver, releaseClause, subsidy);
        CareerRules career = rules.career();
        // A promoted driver's old contract ends just before the new one is checked, and so does a
        // reserve deal with the same team (a race driver isn't also the team's reserve); both are
        // restored if the new one fails
        List<SeatContract> ended = new ArrayList<>();
        promotedFrom.ifPresent(old -> { old.terminate(startSeason, startRound - 1, ContractEndReason.PROMOTED); ended.add(old); });
        if(type == ContractType.RACE)
            for(SeatContract reserve : contractsOfDriver(driverId))
                if(reserve.getType() == ContractType.RESERVE && reserve.getTeamId() == teamId && !reserve.isTerminated()
                        && overlaps(startOf(contract), endOf(contract), startOf(reserve), endOf(reserve))){
                    endBefore(reserve, startSeason, startRound, ContractEndReason.PROMOTED);
                    ended.add(reserve);
                }
        try{
            return finishSigning(contract, driverId, team, type, startSeason);
        }
        catch(RuntimeException e){
            ended.forEach(SeatContract::undoTermination);
            throw e;
        }
    }

    private SeatContract finishSigning(SeatContract contract, long driverId, Team team, ContractType type, int startSeason){
        long teamId = team.getId();
        CareerRules career = rules.career();
        if(!career.isValidContractLength(type, contract.lengthInSeasons()))
            throw new IllegalArgumentException(type == ContractType.RACE
                ? "A race contract must last " + career.minRaceContractSeasons() + " to " + career.maxRaceContractSeasons() + " seasons"
                : "A reserve contract must last " + career.reserveContractSeasons() + " season" + (career.reserveContractSeasons() == 1 ? "" : "s"));

        Series teamSeries = series(team.getSeriesId());
        long minimum = minimumSalary(teamId);
        long floor = type == ContractType.RACE ? minimum : rules.economy().minimumReserveSalary(minimum);   // reserves and endurance seats
        for(long salary : contract.getSalaries())
            if(salary < floor)
                throw new IllegalArgumentException("Salaries for this seat must be at least $" + floor);

        long start = startOf(contract);
        long end = endOf(contract);
        for(SeatContract other : contractsOfDriver(driverId))
            if(other.getType() == type && overlaps(start, end, startOf(other), endOf(other)))
                throw new IllegalArgumentException("Driver " + driverId + " already has a " + type.getDisplayName().toLowerCase() + " contract for that time");
        // Reserve rules: a reserve deal and a race seat at the same time must be compatible
        for(SeatContract other : contractsOfDriver(driverId)){
            if(other.getType() == type || !overlaps(start, end, startOf(other), endOf(other)))
                continue;
            if(type == ContractType.ENDURANCE || other.getType() == ContractType.ENDURANCE)
                continue;   // endurance seats are checked below
            long reserveTeam = type == ContractType.RESERVE ? teamId : other.getTeamId();
            long raceTeam = type == ContractType.RACE ? teamId : other.getTeamId();
            if(!reserveAllowed(reserveTeam, raceTeam))
                throw new IllegalArgumentException(reserveRuleMessage(driverId, reserveTeam, raceTeam));
        }
        List<SeatContract> teamSameType = contractsOfTeam(teamId).stream().filter(c -> c.getType() == type).toList();
        if(type == ContractType.RACE){
            if(isBarred(driverId, teamSeries.getId()))
                throw new IllegalArgumentException("Driver " + driverId + " is a champion barred from " + teamSeries.getName());
            Optional<Series> above = raceSeatAbove(driverId, teamSeries);
            if(above.isPresent())
                throw new IllegalArgumentException("Driver " + driverId + " has raced in " + above.get().getName() + ", so can't drop down to " + teamSeries.getName());
            if(exceeds(teamSameType, start, end, teamSeries.seatsPerTeam()))
                throw new IllegalArgumentException("Team " + teamId + " has no free race seat for that time");
            if(contract.isPayDriver() && exceeds(teamSameType.stream().filter(SeatContract::isPayDriver).toList(), start, end, 1))
                throw new IllegalArgumentException("Team " + teamId + " already has a pay driver for that time");
        }
        else if(type == ContractType.ENDURANCE){
            // Only an endurance (shared-car) team, only a driver with a main race seat in a
            // series of single-driver cars for the whole time, at most one per team
            if(teamSeries.getDriversPerCar() < 2)
                throw new IllegalArgumentException(teamSeries.getName() + " doesn't share cars, so it signs no endurance seats");
            boolean mainSeat = contractsOfDriver(driverId).stream().anyMatch(c -> c.getType() == ContractType.RACE && startOf(c) <= start && endOf(c) >= end
                && series(team(c.getTeamId()).getSeriesId()).getDriversPerCar() == 1);
            if(!mainSeat)
                throw new IllegalArgumentException("Driver " + driverId + " needs a race seat in a series of single-driver cars to take an endurance seat");
            if(exceeds(teamSameType, start, end, 1))
                throw new IllegalArgumentException("Team " + teamId + " already has an endurance seat for that time");
        }
        else{
            if(!teamSeries.isTopTier())
                throw new IllegalArgumentException("Only tier-1 teams sign reserves");
            if(exceeds(teamSameType, start, end, career.maxReservesPerTeam()))
                throw new IllegalArgumentException("Team " + teamId + " already has " + career.maxReservesPerTeam() + " reserves for that time");
        }
        if(contract.getSubsidy().isPresent()){
            long payerId = contract.getSubsidy().get().organizationId();
            Organization payer = organization(payerId);
            if(!payer.isActive())
                throw new IllegalArgumentException("Organization " + payerId + " is inactive");
            if(payer.getManagementStyle() == ManagementStyle.EXTRA_STINGY)
                throw new IllegalArgumentException("Extra Stingy organizations pay no subsidies");
            if(payerId == team.getOrganizationId())
                throw new IllegalArgumentException("An organization cannot subsidize a seat at its own team");
            if(academyOf(driverId, startSeason).filter(a -> a.getOrganizationId() == payerId).isEmpty())
                throw new IllegalArgumentException("Only the organization whose academy holds the driver can subsidize them");
        }
        store(contract);
        refreshStatus(driver(driverId));
        return contract;
    }

    // ---------------------------------------------------------------- mid-season drops and replacements

    // A race driver may be dropped before the next round once at least the Rules'
    // share of their series' races have run, while more than the final rounds remain,
    // if their live position is the underperformance gap or more below expected, they
    // raced for the team last season, and the team hasn't dropped anyone this season
    public boolean atRiskOfDrop(long contractId){
        SeatContract contract = seatContract(contractId);
        if(phase() != Phase.IN_SEASON || contract.getType() != ContractType.RACE || completedRounds() >= latestSeason().roundCount())
            return false;
        Season season = latestSeason();
        int year = season.getYear();
        int round = completedRounds() + 1;
        if(!contract.isActiveIn(year, round) || team(contract.getTeamId()).getStatus() != TeamStatus.ACTIVE)
            return false;
        if(signedAhead(contract.getDriverId(), year))
            return false;   // 2.0: nobody drops a driver they've just signed for next season
        long teamId = contract.getTeamId();
        long seriesId = team(teamId).getSeriesId();
        if(!season.getCalendars().containsKey(seriesId))
            return false;
        int races = season.raceCount(seriesId);
        int run = resultsFor(year, seriesId).size();
        MidSeasonRules midSeason = rules.midSeason();
        if(run < midSeason.dropAfterShare() * races - 1e-9 || races - run <= midSeason.noDropFinalRounds())
            return false;
        if(droppedThisSeason(teamId))
            return false;
        long driverId = contract.getDriverId();
        boolean racedLastSeason = contractsOfDriver(driverId).stream().anyMatch(c -> c.getTeamId() == teamId && c.getType() == ContractType.RACE
            && overlaps(point(year - 1, 1), point(year - 1, Integer.MAX_VALUE), startOf(c), endOf(c)));
        if(!racedLastSeason)
            return false;
        Integer expected = expectedPositions(year, seriesId).get(driverId);
        if(expected == null)
            return false;
        Integer live = regularSeasonPositions(year, seriesId).get(driverId);
        return live != null && live - expected >= rules.career().underperformancePlaces();
    }

    // True if the team has dropped a driver this season
    public boolean droppedThisSeason(long teamId){
        int year = latestSeason().getYear();
        return contractsOfTeam(teamId).stream().anyMatch(c -> c.getEndReason().filter(r -> r == ContractEndReason.DROPPED).isPresent() && c.getTerminatedSeason() == year);
    }

    // Who may fill an open race seat at the team before the next round, in order:
    // its best available reserves, its organization's best available academy drivers,
    // available free agents, then drivers racing for teams one tier lower (any
    // pyramid). Empty if nobody is available. (Signing also needs an open seat.)
    public Optional<Replacements> replacementCandidates(long teamId){
        requireRacingRound("Finding a replacement");
        Team team = activeTeam(teamId);
        int year = latestSeason().getYear();
        int round = completedRounds() + 1;
        int tier = series(team.getSeriesId()).getTier();
        List<Long> reserves = reservesOf(teamId, year, round).stream().filter(d -> canReplace(d, team, year, round)).toList();
        if(!reserves.isEmpty())
            return Optional.of(new Replacements(Replacements.Source.RESERVE, bestRated(reserves)));
        List<Long> academy = academyMembers(team.getOrganizationId(), year).stream().filter(d -> canReplace(d, team, year, round)).toList();
        if(!academy.isEmpty())
            return Optional.of(new Replacements(Replacements.Source.ACADEMY, bestRated(academy)));
        List<Long> free = new ArrayList<>();
        List<Long> lower = new ArrayList<>();
        for(Driver driver : drivers.values()){
            if(!canReplace(driver.getId(), team, year, round))
                continue;
            Optional<SeatContract> seat = raceContractOf(driver.getId(), year, round);
            if(seat.isEmpty())
                free.add(driver.getId());
            else if(series(team(seat.get().getTeamId()).getSeriesId()).getTier() == tier + 1)
                lower.add(driver.getId());
        }
        if(!free.isEmpty())
            return Optional.of(new Replacements(Replacements.Source.FREE_AGENT, free));
        if(!lower.isEmpty())
            return Optional.of(new Replacements(Replacements.Source.LOWER_TIER, lower));
        return Optional.empty();
    }

    // 2.0: whether their organization has already signed them for the season after `year`
    public boolean signedAhead(long driverId, int year){
        return contractsOfDriver(driverId).stream().anyMatch(c -> c.getType() == ContractType.RACE && c.getStartSeason() == year + 1 && c.isActiveIn(year + 1, 1));
    }

    // Not retired, not medically absent next round, not barred, not dropped by this team
    // this season, not already racing for it, and any current race seat is at a lower tier
    private boolean canReplace(long driverId, Team team, int year, int round){
        Driver driver = driver(driverId);
        if(driver.getStatus() == DriverStatus.RETIRED || isBarred(driverId, team.getSeriesId()) || !mayRaceIn(driverId, team.getSeriesId()))
            return false;
        if(absenceCovering(driverId, year, round).filter(a -> a.getReason().isMedical()).isPresent())
            return false;
        if(contractsOfDriver(driverId).stream().anyMatch(c -> c.getTeamId() == team.getId() && c.getEndReason().filter(r -> r == ContractEndReason.DROPPED).isPresent() && c.getTerminatedSeason() == year))
            return false;
        if(!reserveDealsAllow(driverId, team.getId(), year, round))
            return false;
        Optional<SeatContract> seat = raceContractOf(driverId, year, round);
        if(seat.isPresent() && signedAhead(driverId, year))
            return false;
        return seat.isEmpty() || series(team(seat.get().getTeamId()).getSeriesId()).getTier() > series(team.getSeriesId()).getTier();
    }

    private List<Long> bestRated(List<Long> driverIds){
        double best = driverIds.stream().mapToDouble(d -> driver(d).getRating()).max().getAsDouble();
        return driverIds.stream().filter(d -> driver(d).getRating() == best).toList();
    }

    // Ends a contract early: during a season after the last completed round, between
    // seasons before the upcoming season starts. Team folds and retirements end
    // contracts automatically, so those reasons are not accepted here.
    public void terminateContract(long contractId, ContractEndReason reason){
        SeatContract contract = seatContract(contractId);
        if(reason == null)
            throw new IllegalArgumentException("End reason must not be null");
        if(reason == ContractEndReason.TEAM_FOLDED || reason == ContractEndReason.RETIRED || reason == ContractEndReason.SEAT_REMOVED)
            throw new IllegalArgumentException(reason.getDisplayName() + " contract endings happen automatically");
        if(contract.isTerminated())
            throw new IllegalStateException("Contract " + contractId + " has already ended");
        int season;
        int lastRound;
        if(phase() == Phase.IN_SEASON){
            season = latestSeason().getYear();
            lastRound = completedRounds();
        }
        else{
            season = upcomingYear();
            lastRound = 0;
        }
        if(contract.getEndSeason() < season)
            throw new IllegalStateException("Contract " + contractId + " has already expired");
        if(phase() == Phase.OFFSEASON){
            if(reason == ContractEndReason.PROMOTED){
                requireStep(10, "Moving a contracted driver to a new seat");
                if(contract.getType() != ContractType.RACE || !contract.isActiveIn(season, 1))
                    throw new IllegalArgumentException("Only a race contract for next season can end with a move");
            }
            else if(reason == ContractEndReason.RELEASE_CLAUSE || reason == ContractEndReason.BARRED_CHAMPION)
{
                if(reason == ContractEndReason.BARRED_CHAMPION || offseasonStep != 7 || !playerRuns(StaffArea.CONTRACTS, team(contract.getTeamId()).getOrganizationId()))
                    requireStep(6, "Ending a contract for a release clause or a barred champion");
            }
            else if(reason == ContractEndReason.WOMEN_ONLY)
                requireStep(6, "Ending a man's contract in a women-only series");
            else
                throw new IllegalArgumentException(reason.getDisplayName() + " contract endings only happen during a season");
        }
        else{
            if(reason == ContractEndReason.PROMOTED)
                throw new IllegalArgumentException("A mid-season promotion happens automatically when a higher-tier team signs the driver");
            if(reason == ContractEndReason.BARRED_CHAMPION)
                throw new IllegalArgumentException("Barred champions lose their seats between seasons");
            if(reason == ContractEndReason.WOMEN_ONLY)
                throw new IllegalArgumentException("A series becomes women only between seasons");
            if(reason == ContractEndReason.DROPPED){
                requireRacingRound("Dropping a driver");
                if(!atRiskOfDrop(contractId))
                    throw new IllegalArgumentException("Driver " + contract.getDriverId() + " can't be dropped: a drop needs a run below expectation (see MidSeasonRules), once per team per season, for a driver who raced for the team last season");
            }
        }
        switch(reason){
            case RELEASE_CLAUSE -> {
                requireOffseason("Triggering a release clause");
                if(!contract.hasReleaseClause())
                    throw new IllegalArgumentException("Contract " + contractId + " has no release clause");
                if(!underperformed(contract.getDriverId(), lastClosedYear()))
                    throw new IllegalArgumentException("A release clause triggers only after finishing " + rules.career().underperformancePlaces() + " or more places below expected");
            }
            case BARRED_CHAMPION -> {
                if(!isBarred(contract.getDriverId(), team(contract.getTeamId()).getSeriesId()))
                    throw new IllegalArgumentException("Driver " + contract.getDriverId() + " is not barred from this series");
            }
            case WOMEN_ONLY -> {
                if(openToGender(contract.getDriverId(), team(contract.getTeamId()).getSeriesId()))
                    throw new IllegalArgumentException("Driver " + contract.getDriverId() + " may race in this series");
            }
            default -> {}
        }
        contract.terminate(season, lastRound, reason);
        refreshStatus(driver(contract.getDriverId()));
    }

    // Academy recruitment, between seasons, for drivers at or under the join age in the upcoming season
    public AcademyContract addAcademyContract(long driverId, long organizationId){
        requireSetupOrStep(9, "Joining an academy");
        Driver driver = activeDriver(driverId);
        Organization owner = organization(organizationId);
        if(!owner.isActive())
            throw new IllegalArgumentException("Organization " + organizationId + " is inactive");
        if(!runsAcademy(organizationId))
            throw new IllegalArgumentException(owner.getName() + " has no tier-1 team, so it doesn't recruit academy drivers (they could never graduate)");
        int upcoming = upcomingYear();
        if(driver.ageAtThisTime(upcoming) > rules.career().academyMaxJoinAge())
            throw new IllegalArgumentException("Drivers join an academy at " + rules.career().academyMaxJoinAge() + " or younger");
        if(academyOf(driverId, upcoming).isPresent())
            throw new IllegalArgumentException("Driver " + driverId + " is already in an academy");
        if(academyContracts.values().stream().anyMatch(a -> a.getDriverId() == driverId && a.getOrganizationId() == organizationId))
            throw new IllegalArgumentException("Driver " + driverId + " has already been in organization " + organizationId + "'s academy");
        if(raceContractOf(driverId, upcoming, 1).filter(c -> series(team(c.getTeamId()).getSeriesId()).isTopTier()).isPresent())
            throw new IllegalArgumentException("Drivers with a tier-1 race seat don't join academies");
        if(phase() == Phase.OFFSEASON){
            int allowed = academyPlaces(organizationId);
            long joined = academyContracts.values().stream().filter(a -> a.getOrganizationId() == organizationId && a.getJoinedSeason() == upcoming).count();
            if(joined >= allowed)
                throw new IllegalStateException(playerRuns(StaffArea.ACADEMY, organizationId) ? "You can take " + allowed + " academy drivers a season"
                    : "A " + owner.getManagementStyle().getDisplayName() + " organization recruits " + allowed + " academy driver(s) a season");
        }
        AcademyContract place = new AcademyContract(academyContracts.size(), driverId, organizationId, upcoming);
        store(place);
        return place;
    }

    // Only an active organization with an active tier-1 team recruits academy drivers, since
    // academy drivers graduate to their organization's tier-1 team. Members who joined
    // before it lost that team stay until they leave the usual way.
    public boolean runsAcademy(long organizationId){
        Organization owner = organization(organizationId);
        return owner.isActive() && activeTeamsOf(organizationId).stream().anyMatch(t -> series(t.getSeriesId()).isTopTier());
    }

    // Offseason academy exit; the driver's last academy season is the one just played.
    // Retirement and inactive organizations end academy places automatically.
    public void exitAcademy(long academyContractId, AcademyExitReason reason){
        AcademyContract place = academyContract(academyContractId);
        if(reason == null)
            throw new IllegalArgumentException("Exit reason must not be null");
        boolean letGo = reason == AcademyExitReason.DROPPED && playerRuns(StaffArea.ACADEMY, place.getOrganizationId());   // 2.0: whenever the owner likes
        if(reason == AcademyExitReason.GRADUATED)
            requireStep(12, "Graduating from an academy");
        else if(reason != AcademyExitReason.RETIRED && reason != AcademyExitReason.ORGANIZATION_INACTIVE && !(letGo && offseasonStep == 9))
            requireStep(6, "Leaving an academy");
        if(reason == AcademyExitReason.RETIRED || reason == AcademyExitReason.ORGANIZATION_INACTIVE)
            throw new IllegalArgumentException(reason.getDisplayName() + " academy exits happen automatically");
        if(place.hasExited())
            throw new IllegalStateException("Academy contract " + academyContractId + " has already ended");
        int closed = lastClosedYear();
        int upcoming = closed + 1;
        if(place.getJoinedSeason() > closed)
            throw new IllegalStateException("A driver who joined this offseason has not yet had an academy season");
        long driverId = place.getDriverId();
        CareerRules career = rules.career();
        switch(reason){
            case GRADUATED -> {
                if(!holdsOwnTierOneSeat(place, upcoming))
                    throw new IllegalArgumentException("Graduation needs a tier-1 race seat with the organization's own team");
            }
            case AGE_LIMIT -> {
                if(driver(driverId).ageAtThisTime(upcoming) < career.academyExitAge())
                    throw new IllegalArgumentException("Drivers reach the academy age limit at " + career.academyExitAge());
            }
            case DROPPED -> {
                if(!letGo && consecutiveUnderperformances(driverId) < career.academyDropChanceAfter())
                    throw new IllegalArgumentException("Dropping needs " + career.academyDropChanceAfter() + " underperforming seasons in a row");
            }
            case NO_SEAT -> {
                int needed = career.academyNoSeatSeasons();
                if(closed - needed + 1 < place.getJoinedSeason())
                    throw new IllegalArgumentException("Leaving without a seat needs " + needed + " academy seasons");
                for(int year = closed - needed + 1; year <= closed; year++)
                    if(hadRaceSeat(driverId, year))
                        throw new IllegalArgumentException("Driver " + driverId + " had a race seat in " + year);
            }
            default -> {}
        }
        place.exit(closed, reason);
    }

    // An academy member who has had an academy season and holds a tier-1 race seat
    // with the organization's own team next season; they graduate in step 12
    public boolean canGraduate(long academyContractId){
        AcademyContract place = academyContract(academyContractId);
        if(phase() != Phase.OFFSEASON || place.hasExited() || place.getJoinedSeason() > lastClosedYear())
            return false;
        return holdsOwnTierOneSeat(place, upcomingYear());
    }

    private boolean holdsOwnTierOneSeat(AcademyContract place, int season){
        return contractsOfDriver(place.getDriverId()).stream().anyMatch(c -> c.getType() == ContractType.RACE && c.isActiveIn(season, 1)
            && team(c.getTeamId()).getOrganizationId() == place.getOrganizationId() && series(team(c.getTeamId()).getSeriesId()).isTopTier());
    }

    // Race seats at a team not yet covered for the upcoming season
    public int openRaceSeats(long teamId){
        Team team = team(teamId);
        return series(team.getSeriesId()).seatsPerTeam() - raceDriversOf(teamId, signingYear(), signingRound()).size();
    }

    // An injured free agent may sign only if they'll miss at most the Rules' share of the series' calendar
    private void checkInjuredSigning(long driverId, Team team){
        int year = upcomingYear();
        if(upcomingCalendars == null || !upcomingCalendars.containsKey(team.getSeriesId()))
            return;
        int races = upcomingCalendars.get(team.getSeriesId()).size();
        int missed = 0;
        for(int round = 1; round <= races; round++)
            if(absenceCovering(driverId, year, round).filter(a -> a.getReason().isMedical()).isPresent())
                missed++;
        int allowed = rules.career().maxInjuredRacesToSign(races);
        if(missed > allowed)
            throw new IllegalArgumentException("Driver " + driverId + " will miss " + missed + " races; an injured free agent may miss at most " + allowed);
    }

    // A driver who left a seat this offseason to move signs only a step up (see isStepUp)
    private void checkMove(long driverId, Team team){
        int year = upcomingYear();
        for(SeatContract left : contractsOfDriver(driverId)){
            if(left.getEndReason().orElse(null) != ContractEndReason.PROMOTED || left.getTerminatedSeason() != year || left.getTerminatedLastRound() != 0)
                continue;
            Series from = series(team(left.getTeamId()).getSeriesId());
            if(isStepUp(from.getId(), team.getSeriesId()))
                return;
            throw new IllegalArgumentException("Driver " + driverId + " left a seat in " + from.getName() + " to move, so can only sign a step up from it");
        }
    }

    // 1.3: a contracted driver may leave only for a step up: a higher tier in the same pyramid,
    // or a seat worth more (pyramid prestige × the market's tier score). Same-tier moves wait
    // for the contract to end. F2 to WEC (0.6 to 0.7) is a step up; F2 to IMSA (0.6 to 0.6) isn't.
    public boolean isStepUp(long fromSeriesId, long toSeriesId){
        Series from = series(fromSeriesId), to = series(toSeriesId);
        if(from.getPyramidId() == to.getPyramidId())
            return to.getTier() < from.getTier();
        return seatScore(to) > seatScore(from) + 1e-9;
    }

    // A seat's standing: pyramid prestige × the market's tier score
    public double seatScore(Series s){
        return pyramid(s.getPyramidId()).getPrestige() * rules.market().tierScore(s.getTier());
    }

    // Where a driver's career stands: the series of their race seat for the upcoming season,
    // or else of their most recent race seat; empty for a driver who has never had one
    public Optional<Series> careerSeries(long driverId){
        int year = phase() == Phase.IN_SEASON ? latestSeason().getYear() : upcomingYear();
        Optional<SeatContract> seat = raceContractOf(driverId, year, 1);
        if(seat.isEmpty())
            seat = contractsOfDriver(driverId).stream().filter(c -> c.getType() == ContractType.RACE && c.getStartSeason() <= year)
                .max(Comparator.comparingInt(SeatContract::getStartSeason).thenComparingInt(SeatContract::getStartRound).thenComparingLong(SeatContract::getId));
        return seat.map(c -> series(team(c.getTeamId()).getSeriesId()));
    }

    // Seasons in a row, back from `year`, in which the driver raced for the team
    public int seasonsAtTeam(long driverId, long teamId, int year){
        int seasons = 0;
        for(int y = year; y >= firstYear; y--){
            int season = y;
            boolean raced = contractsOfDriver(driverId).stream().anyMatch(c -> c.getTeamId() == teamId && c.getType() == ContractType.RACE
                && overlaps(point(season, 1), point(season, Integer.MAX_VALUE), startOf(c), endOf(c)));
            if(!raced)
                break;
            seasons++;
        }
        return seasons;
    }

    // ---------------------------------------------------------------- seasons and rounds

    // Next season's calendars: every series needs one with at least one race, and
    // only existing series and tracks may appear. Set during setup or in step 5.
    public void setCalendars(Map<Long, List<Long>> calendars){
        setCalendars(calendars, Map.of());
    }

    // As above, with some races given their own length (series ID to round to length);
    // every other race uses its series' length
    public void setCalendars(Map<Long, List<Long>> calendars, Map<Long, Map<Integer, RaceLength>> raceLengths){
        setCalendars(calendars, raceLengths, Map.of());
    }

    // As above, with each series' races in given weeks (in order, at most Season.MAX_WEEKENDS, up to
    // Season.MAX_RACES_PER_WEEK in one week; a series left out races in weeks 1, 2, 3...). Race
    // lengths, guest races and names are keyed by round (Season.roundsFor): a race's week unless
    // some series races more than once in a week.
    public void setCalendars(Map<Long, List<Long>> calendars, Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, List<Integer>> weekends){
        setCalendars(calendars, raceLengths, weekends, Map.of());
    }

    // As above, with some races open to guest entries (series ID to the races' weekends)
    public void setCalendars(Map<Long, List<Long>> calendars, Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, List<Integer>> weekends,
                             Map<Long, java.util.Set<Integer>> openToGuests){
        setCalendars(calendars, raceLengths, weekends, openToGuests, Map.of());
    }

    // 2.1: as above, with sprints and races scored by their own system (series ID to round to
    // format; see RaceFormat). A class has its series' sprints and race scoring.
    public void setCalendars(Map<Long, List<Long>> calendars, Map<Long, Map<Integer, RaceLength>> raceLengths, Map<Long, List<Integer>> weekends,
                             Map<Long, java.util.Set<Integer>> openToGuests, Map<Long, Map<Integer, RaceFormat>> formats){
        requireSetupOrStep(5, "Setting calendars");
        if(formats == null)
            throw new IllegalArgumentException("Race formats must not be null");
        if(openToGuests == null)
            throw new IllegalArgumentException("Guest races must not be null");
        for(long id : openToGuests.keySet())
            if(series.containsKey(id) && series(id).isClass() && !openToGuests.get(id).isEmpty())
                throw new IllegalArgumentException(series(id).getName() + " is a class; open its series' races to guests instead");
        if(weekends == null)
            throw new IllegalArgumentException("Weekends must not be null");
        if(series.isEmpty())
            throw new IllegalStateException("The universe needs at least one series");
        if(calendars == null || raceLengths == null)
            throw new IllegalArgumentException("Calendars must not be null");
        // Classes race in their host's races: their calendars follow the host's
        Map<Long, List<Long>> complete = new LinkedHashMap<>(calendars);
        Map<Long, List<Integer>> allWeekends = new LinkedHashMap<>(weekends);
        for(Series s : series.values())
            if(s.isClass()){
                List<Long> hostCalendar = calendars.get(s.getHostSeriesId().get());
                if(weekends.containsKey(s.getId()) && !weekends.get(s.getId()).equals(weekends.get(s.getHostSeriesId().get())))
                    throw new IllegalArgumentException(s.getName() + " is a class; it races on " + series(s.getHostSeriesId().get()).getName() + "'s weekends");
                if(weekends.containsKey(s.getHostSeriesId().get()))
                    allWeekends.put(s.getId(), weekends.get(s.getHostSeriesId().get()));
                if(raceLengths.containsKey(s.getId()))
                    throw new IllegalArgumentException(s.getName() + " is a class; its races are as long as " + series(s.getHostSeriesId().get()).getName() + "'s");
                if(hostCalendar == null)
                    continue;   // reported below as a missing calendar
                if(calendars.containsKey(s.getId()) && !calendars.get(s.getId()).equals(hostCalendar))
                    throw new IllegalArgumentException(s.getName() + " is a class; it races in " + series(s.getHostSeriesId().get()).getName() + "'s races");
                complete.put(s.getId(), hostCalendar);
            }
        calendars = complete;
        Map<Long, List<Integer>> weeks = new LinkedHashMap<>();
        for(Map.Entry<Long, List<Long>> calendar : calendars.entrySet()){
            if(calendar.getValue() == null)
                throw new IllegalArgumentException("Calendars cannot contain null values");
            List<Integer> given = allWeekends.get(calendar.getKey());
            if(given != null && given.size() != calendar.getValue().size())
                throw new IllegalArgumentException("Series " + calendar.getKey() + " needs a week for each of its " + calendar.getValue().size() + " races");
            weeks.put(calendar.getKey(), given != null ? given : java.util.stream.IntStream.rangeClosed(1, calendar.getValue().size()).boxed().toList());
        }
        for(long id : allWeekends.keySet())
            if(!calendars.containsKey(id))
                throw new IllegalArgumentException("Series " + id + " has weeks but no calendar");
        Season draft = new Season(seasons.size(), upcomingYear(), calendars, Map.of(), Map.of(), raceLengths, playoffFormats(calendars.keySet()),
            Season.roundsFor(weeks, Season.MAX_ROUNDS_PER_WEEK), openToGuests, weeks);
        if(!draft.getCalendars().keySet().equals(series.keySet()))
            throw new IllegalArgumentException("Every series needs a calendar, and only existing series can have one");
        draft.setFormats(withClassSprints(formats));
        for(Map.Entry<Long, List<Long>> calendar : draft.getCalendars().entrySet()){
            Discipline races = discipline(calendar.getKey());
            for(long trackId : calendar.getValue())
                if(!races.racesAt(track(trackId).getDiscipline()))   // 1.3
                    throw new IllegalArgumentException(series(calendar.getKey()).getName() + " races " + races.getDisplayName().toLowerCase() + "s, so it can't race at "
                        + track(trackId).getName() + " (a " + track(trackId).getDiscipline().getTrackName() + ")");
        }
        upcomingCalendars = draft.getCalendars();
        upcomingRaceLengths = draft.getRaceLengths();
        upcomingWeekends = draft.getWeekends();
        upcomingWeeks = draft.getWeeks();
        upcomingGuestRaces = draft.getGuestRaces();
        upcomingFormats = draft.getFormats();
        upcomingRaceNames = Map.of();
    }

    // A class races in its host's races, so it has their sprints and scoring; it can't set its own.
    // Scoring systems must exist.
    private Map<Long, Map<Integer, RaceFormat>> withClassSprints(Map<Long, Map<Integer, RaceFormat>> formats){
        Map<Long, Map<Integer, RaceFormat>> all = new LinkedHashMap<>();
        for(Map.Entry<Long, Map<Integer, RaceFormat>> e : formats.entrySet()){
            if(e.getKey() == null || e.getValue() == null)
                throw new IllegalArgumentException("Race formats cannot contain null values");
            Series s = series(e.getKey());
            for(RaceFormat f : e.getValue().values()){
                if(f == null)
                    throw new IllegalArgumentException("Race formats cannot contain null values");
                f.scoringSystemId().ifPresent(this::scoringSystem);
                if(s.isClass() && !f.isNormal())
                    throw new IllegalArgumentException(s.getName() + " is a class; it has its series' sprints and race scoring");
            }
            if(!s.isClass())
                all.put(e.getKey(), new java.util.TreeMap<>(e.getValue()));
        }
        for(Series s : series.values())
            if(s.isClass() && all.containsKey(s.getHostSeriesId().get()))
                all.put(s.getId(), all.get(s.getHostSeriesId().get()));
        return all;
    }

    // 2.1: the sprints and races with their own scoring in the calendars just set
    public static final int MAX_CALENDAR_DRAFT = 2_000_000;   // characters

    // 2.1: the setup page's calendar draft, kept as the editor wrote it; only the start reads its races (GameServer checks them then)
    public java.util.Optional<String> setupCalendarDraft(){
        return phase() == Phase.SETUP ? java.util.Optional.ofNullable(setupCalendarDraft) : java.util.Optional.empty();
    }

    public void setSetupCalendarDraft(String draft){
        requireSetup("Keeping a calendar draft");
        setupCalendarDraft = draft == null ? null : checkedDraft(draft);
    }

    private static String checkedDraft(String draft){
        if(draft.length() > MAX_CALENDAR_DRAFT)
            throw new IllegalArgumentException("The calendar draft is too long");
        if(!draft.startsWith("{") || !draft.endsWith("}"))
            throw new IllegalArgumentException("A calendar draft is a JSON object");
        return draft;
    }

    public Map<Long, Map<Integer, RaceFormat>> upcomingFormats(){
        return phase() == Phase.IN_SEASON || upcomingCalendars == null ? Map.of() : upcomingFormats;
    }

    // How a season's race is scored: its own system, or its series'
    public ScoringSystem scoringFor(long seriesId, int year, int round){
        return scoringSystem(season(year).formatFor(seriesId, round).scoringSystemId().orElse(series(seriesId).getScoringSystemId()));
    }

    // The week of each race in the calendars just set (the same as upcomingWeekends without doubled weeks)
    public Map<Long, List<Integer>> upcomingWeeks(){
        return phase() == Phase.IN_SEASON || upcomingCalendars == null ? Map.of() : upcomingWeeks;
    }

    // Names for races in the calendars just set (series ID to weekend to name), replacing any
    // given before; a race left out, or given a blank name, is called after its track. Classes
    // race in their series' races, so they take its names. Only between seasons, not mid-season.
    public void setRaceNames(Map<Long, Map<Integer, String>> names){
        requireSetupOrStep(5, "Naming races");
        if(upcomingCalendars == null)
            throw new IllegalStateException("Set the calendars before naming races");
        if(names == null)
            throw new IllegalArgumentException("Race names must not be null");
        Map<Long, Map<Integer, String>> kept = new LinkedHashMap<>();
        for(Map.Entry<Long, Map<Integer, String>> entry : names.entrySet()){
            Series target = series(entry.getKey());
            if(target.isClass() && !entry.getValue().isEmpty())
                throw new IllegalArgumentException(target.getName() + " is a class; name its series' races instead");
            List<Integer> weekends = upcomingWeekends.getOrDefault(target.getId(),
                java.util.stream.IntStream.rangeClosed(1, upcomingCalendars.get(target.getId()).size()).boxed().toList());
            Map<Integer, String> rounds = new java.util.TreeMap<>();
            for(Map.Entry<Integer, String> race : entry.getValue().entrySet()){
                if(!weekends.contains(race.getKey()))
                    throw new IllegalArgumentException(target.getName() + " doesn't race on weekend " + race.getKey());
                String name = race.getValue() == null ? "" : race.getValue().strip();
                if(name.length() > 60)
                    throw new IllegalArgumentException("A race name is at most 60 characters");
                if(!name.isEmpty())
                    rounds.put(race.getKey(), name);
            }
            if(!rounds.isEmpty())
                kept.put(target.getId(), Collections.unmodifiableMap(rounds));
        }
        upcomingRaceNames = Collections.unmodifiableMap(kept);
    }

    public Map<Long, Map<Integer, String>> upcomingRaceNames(){
        return phase() == Phase.IN_SEASON || upcomingCalendars == null ? Map.of() : upcomingRaceNames;
    }

    // A race's own name, if it was given one (a class's races carry its series' names)
    public Optional<String> raceName(long seriesId, int season, int round){
        Series target = series(seriesId);
        long named = target.getHostSeriesId().orElse(seriesId);
        return Optional.ofNullable(raceNames.get(new RoundKey(season, round, named)));
    }

    // What a race is called: its own name, or else its track's name
    public String raceTitle(long seriesId, int season, int round){
        Optional<String> name = raceName(seriesId, season, round);
        if(name.isPresent())
            return name.get();
        Season s = season(season);
        int index = s.weekendsFor(seriesId).indexOf(round);
        if(index < 0)
            throw new IllegalArgumentException(series(seriesId).getName() + " doesn't race on weekend " + round + " of " + season);
        if(s.isSprint(seriesId, round))   // 2.1: named after its race
            return raceTitle(seriesId, season, s.weekendsFor(seriesId).get(index + 1)) + " Sprint";
        return track(s.getCalendars().get(seriesId).get(index)).getName(season);
    }

    public String raceTitle(RaceResult result){
        if(result.isSprint())
            return raceTitle(result.getSeriesId(), result.getSeason(), result.getRound());
        return raceName(result.getSeriesId(), result.getSeason(), result.getRound()).orElse(track(result.getTrackId()).getName(result.getSeason()));
    }

    // Every named race of a season, by series and weekend (classes not listed; they follow their series)
    public Map<Long, Map<Integer, String>> raceNamesOf(int season){
        Map<Long, Map<Integer, String>> names = new LinkedHashMap<>();
        for(Map.Entry<RoundKey, String> e : raceNames.entrySet())
            if(e.getKey().season() == season)
                names.computeIfAbsent(e.getKey().id(), k -> new java.util.TreeMap<>()).put(e.getKey().round(), e.getValue());
        return names;
    }

    public Map<Long, java.util.Set<Integer>> upcomingGuestRaces(){
        return phase() == Phase.IN_SEASON || upcomingCalendars == null ? Map.of() : upcomingGuestRaces;
    }

    // ---------------------------------------------------------------- guest entries

    // A one-off entry for the round about to run, after the lineups are set and before the
    // race: the series' race must be open to guests; the team, from another series (not a
    // class of this one), must have the weekend off and enter one car; the driver must be one
    // of its race drivers, not absent and not racing anywhere else this round.
    public GuestEntry addGuestEntry(long seriesId, long teamId, long driverId){
        int round = requireRacingRound("Entering a guest");
        Season season = latestSeason();
        int year = season.getYear();
        Series host = series(seriesId);
        if(!season.getCalendars().containsKey(seriesId) || season.trackFor(seriesId, round).isEmpty() || !season.openToGuests(seriesId, round))
            throw new IllegalArgumentException(host.getName() + "'s race in round " + round + " isn't open to guests");
        if(resultBySeries.containsKey(new RoundKey(year, round, seriesId)))
            throw new IllegalStateException(host.getName() + " round " + round + " has already run");
        Team team = activeTeam(teamId);
        if(hostOf(team.getSeriesId()).getId() == hostOf(seriesId).getId())
            throw new IllegalArgumentException(team.getName() + " already races in " + host.getName());
        if(discipline(team.getSeriesId()) != discipline(seriesId))   // 1.3
            throw new IllegalArgumentException(team.getName() + " doesn't race " + discipline(seriesId).getDisplayName().toLowerCase() + "s");
        if(season.getCalendars().containsKey(team.getSeriesId()) && season.trackFor(team.getSeriesId(), round).isPresent())
            throw new IllegalArgumentException(team.getName() + "'s own series races in round " + round);
        if(raceContractOf(driverId, year, round).filter(c -> c.getTeamId() == teamId).isEmpty())
            throw new IllegalArgumentException("Driver " + driverId + " doesn't race for " + team.getName());
        requireOpenTo(driverId, seriesId);
        if(absenceCovering(driverId, year, round).isPresent())
            throw new IllegalArgumentException("Driver " + driverId + " is absent");
        if(lineupByDriver.containsKey(new RoundKey(year, round, driverId)))
            throw new IllegalArgumentException("Driver " + driverId + " is already in a lineup this round");
        for(GuestEntry other : guestEntries.values())
            if(other.season() == year && other.round() == round && (other.teamId() == teamId || other.driverId() == driverId))
                throw new IllegalArgumentException(other.teamId() == teamId ? team.getName() + " already has a guest entry this round" : "Driver " + driverId + " is already a guest this round");
        GuestEntry entry = new GuestEntry(guestEntries.size(), year, round, seriesId, teamId, driverId);
        guestEntries.put(entry.id(), entry);
        return entry;
    }

    // A series' guest entries in a season's round
    public List<GuestEntry> guestEntries(long seriesId, int year, int round){
        return guestEntries.values().stream().filter(g -> g.seriesId() == seriesId && g.season() == year && g.round() == round).toList();
    }

    public Collection<GuestEntry> guestEntries(){
        return Collections.unmodifiableCollection(guestEntries.values());
    }

    // True if the driver raced the round as a guest
    public boolean isGuest(long driverId, int year, int round){
        return guestEntries.values().stream().anyMatch(g -> g.driverId() == driverId && g.season() == year && g.round() == round);
    }

    // The weekend of each race in the upcoming calendars
    public Map<Long, List<Integer>> upcomingWeekends(){
        return phase() == Phase.IN_SEASON || upcomingCalendars == null ? Map.of() : upcomingWeekends;
    }

    // The calendars set for the upcoming season, if any
    public Optional<Map<Long, List<Long>>> upcomingCalendars(){
        return phase() == Phase.IN_SEASON ? Optional.empty() : Optional.ofNullable(upcomingCalendars);
    }

    // The playoff formats of the given series that have playoffs
    private Map<Long, PlayoffFormat> playoffFormats(java.util.Set<Long> seriesIds){
        Map<Long, PlayoffFormat> formats = new LinkedHashMap<>();
        for(long id : seriesIds)
            if(series.containsKey(id))
                series(id).getPlayoffs().ifPresent(format -> formats.put(id, format));
        return formats;
    }

    // The races given their own length in the upcoming calendars
    public Map<Long, Map<Integer, RaceLength>> upcomingRaceLengths(){
        return phase() == Phase.IN_SEASON || upcomingCalendars == null ? Map.of() : upcomingRaceLengths;
    }

    // How long a season's race is: its own length, or its series'
    public RaceLength raceLengthFor(long seriesId, int year, int round){
        Season season = season(year);
        season.trackFor(seriesId, round).orElseThrow(() -> new IllegalArgumentException(series(seriesId).getName() + " has no race in round " + round));
        long host = hostOf(seriesId).getId();   // a class runs in its host's race
        return season.raceLengthFor(host, round).orElse(series(host).getRaceLength());
    }

    // Laps in a season's race: from its length, its track and (for a timed race) the
    // average lap time of a series at that tier
    // A class's leader completes the laps that fit in the host leader's race time at the class's pace
    public int totalLapsFor(long seriesId, int year, int round){
        RaceLength length = raceLengthFor(seriesId, year, round);
        Track track = track(season(year).trackFor(seriesId, round).getAsLong());
        Series host = hostOf(seriesId);
        int hostLaps = length.lapsFor(track.getLengthMetres(year), lapMillisFor(host.getId(), track, year));
        if(host.getId() == seriesId)
            return hostLaps;
        return (int) Math.max(1, Math.floor(hostLaps * lapMillisFor(host.getId(), track, year) / lapMillisFor(seriesId, track, year) + 1e-9));
    }

    // Setup shortcut: sets the first season's calendars and starts it
    public Season startSeason(Map<Long, List<Long>> calendars){
        requireSetup("Starting a season with new calendars");
        setCalendars(calendars);
        return startSeason();
    }

    // Starts the upcoming season with the calendars already set (during setup, or
    // in offseason step 12). Every series needs between its minimum and maximum
    // active teams; ratings are snapshotted here.
    public Season startSeason(){
        if(phase() == Phase.IN_SEASON)
            throw new IllegalStateException("Starting a season is only possible between seasons");
        if(phase() == Phase.OFFSEASON){
            requireStep(12, "Starting the season");
            for(AcademyContract place : academyContracts.values())
                if(canGraduate(place.getId()))
                    throw new IllegalStateException("Driver " + place.getDriverId() + " has a tier-1 seat with their academy's team and must graduate first");
        }
        if(upcomingCalendars == null)
            throw new IllegalStateException("Set the calendars before starting the season");
        Map<Long, List<Long>> calendars = upcomingCalendars;
        int year = upcomingYear();
        Map<Long, Double> driverRatings = new LinkedHashMap<>();
        for(Driver driver : drivers.values())
            if(driver.getStatus() != DriverStatus.RETIRED)
                driverRatings.put(driver.getId(), driver.getRating());
        Map<Long, TeamRatingSnapshot> teamRatings = new LinkedHashMap<>();
        for(Team team : teams.values())
            if(team.getStatus() == TeamStatus.ACTIVE)
                teamRatings.put(team.getId(), carNow(team));
        Map<Long, Double> specShares = new LinkedHashMap<>();
        for(Series s : series.values())
            s.getSpecShare().ifPresent(share -> specShares.put(s.getId(), share));
        Season season = new Season(seasons.size(), year, calendars, driverRatings, teamRatings, upcomingRaceLengths, playoffFormats(calendars.keySet()), upcomingWeekends, upcomingGuestRaces, upcomingWeeks, specShares);
        Map<Long, TyreSupply> tyres = new LinkedHashMap<>();
        for(Series s : series.values())
            s.getTyres().ifPresent(supply -> tyres.put(s.getId(), supply));
        season.setTyres(tyres);
        Map<Long, Map<Integer, RaceFormat>> formats = new LinkedHashMap<>(upcomingFormats);
        formats.keySet().retainAll(calendars.keySet());
        season.setFormats(formats);
        if(series.isEmpty())
            throw new IllegalStateException("The universe needs at least one series");
        if(!season.getCalendars().keySet().equals(series.keySet()))
            throw new IllegalArgumentException("Every series needs a calendar, and only existing series can have one");
        for(List<Long> calendar : season.getCalendars().values())
            for(long trackId : calendar)
                track(trackId);
        for(Series s : series.values()){
            int active = activeTeamsIn(s.getId()).size();
            // A lowered maximum never removes teams, so only setup grids must fit under it
            if(active < s.getMinTeams() || (phase() == Phase.SETUP && active > s.getMaxTeams()))
                throw new IllegalStateException(s.getName() + " has " + active + " active teams; it needs " + s.getMinTeams() + " to " + s.getMaxTeams());
        }
        if(phase() == Phase.SETUP || offseasonStep == 12){
            List<Long> unnumbered = driversNeedingCarNumbers();
            if(!unnumbered.isEmpty())
                throw new IllegalStateException("Every race driver needs a car number first; driver " + unnumbered.get(0) + " has none");
        }
        if(player != null){
            engineers.payEveryone(year);
            development.seasonStarts(year);
        }
        seasons.put(season.getId(), season);
        upcomingRaceNames.forEach((seriesId, rounds) -> rounds.forEach((round, name) -> raceNames.put(new RoundKey(year, round, seriesId), name)));
        upcomingCalendars = null;
        upcomingRaceLengths = Map.of();
        upcomingWeekends = Map.of();
        upcomingWeeks = Map.of();
        upcomingGuestRaces = Map.of();
        upcomingFormats = Map.of();
        upcomingRaceNames = Map.of();
        setupCalendarDraft = null;
        offseasonStep = 0;
        drivers.values().forEach(this::refreshStatus);
        return season;
    }

    // An injury, illness or call-up starting with the next round. A driver with a
    // race seat is absent from that team; one without may be absent from a team
    // they are a reserve for, or from none.
    public Absence addAbsence(long driverId, OptionalLong teamId, int endSeason, int endRound, AbsenceReason reason){
        int round = requireRacingRound("Recording an absence");
        Season season = latestSeason();
        int year = season.getYear();
        activeDriver(driverId);
        if(teamId == null || reason == null)
            throw new IllegalArgumentException("Team ID and reason must not be null");
        Optional<SeatContract> raceSeat = raceContractOf(driverId, year, round);
        if(raceSeat.isPresent()){
            if(teamId.isEmpty() || teamId.getAsLong() != raceSeat.get().getTeamId())
                throw new IllegalArgumentException("Driver " + driverId + " races for team " + raceSeat.get().getTeamId() + ", so the absence is from that team");
        }
        else if(reason == AbsenceReason.CALL_UP)
            throw new IllegalArgumentException("Only a driver with a race seat can be called up away from it");
        else if(teamId.isPresent() && reserveContractOf(driverId, year, round).filter(c -> c.getTeamId() == teamId.getAsLong()).isEmpty())
            throw new IllegalArgumentException("Driver " + driverId + " has no contract with team " + teamId.getAsLong());
        if(endSeason == year && endRound > season.roundCount())
            throw new IllegalArgumentException("The " + year + " season has only " + season.roundCount() + " rounds");
        if(reason.isMedical() && teamId.isPresent() && season.trackFor(team(teamId.getAsLong()).getSeriesId(), round).isEmpty())
            throw new IllegalArgumentException("Driver " + driverId + "'s series doesn't race in round " + round + ", so nobody there can be injured or ill");
        Absence absence = new Absence(absences.size(), driverId, teamId, year, round, endSeason, endRound, reason);
        for(Absence other : absences.values())
            if(other.getDriverId() == driverId && overlaps(absenceStart(absence), absenceEnd(absence), absenceStart(other), absenceEnd(other)))
                throw new IllegalArgumentException("Driver " + driverId + " is already absent for part of that time");
        store(absence);
        return absence;
    }

    // Every lineup for the next round, set together: one per team racing that
    // round, and only those teams. Checked as a whole and stored all or nothing.
    //   - Contracted drivers who are available must race for their team.
    //   - Stand-ins must be the team's reserves or its organization's academy drivers,
    //     and not barred champions at that tier.
    //   - Stand-in order: every available reserve first, then academy drivers by
    //     highest driver rating, then an empty seat. Reserves and academy drivers are
    //     available even if they race for another team (they get called up); they are
    //     unavailable only when medically absent or standing in for another team.
    //   - Racing for someone other than your own team needs a recorded call-up when
    //     your own team races that round, and every call-up must be used.
    //   - Nobody absent races, and nobody races twice.
    public List<Lineup> setLineups(Map<Long, List<OptionalLong>> seatsByTeam){
        int round = requireRacingRound("Setting lineups");
        Season season = latestSeason();
        int year = season.getYear();
        if(seatsByTeam == null)
            throw new IllegalArgumentException("Lineups must not be null");
        List<Team> racing = new ArrayList<>();
        for(Team team : teams.values())
            if(team.getStatus() == TeamStatus.ACTIVE && season.trackFor(team.getSeriesId(), round).isPresent())
                racing.add(team);
        for(Team team : racing)
            if(lineupByTeam.containsKey(new RoundKey(year, round, team.getId())))
                throw new IllegalStateException("Lineups for round " + round + " are already set");
        List<Long> unnumbered = driversNeedingCarNumbers();
        if(!unnumbered.isEmpty())
            throw new IllegalStateException("Driver " + unnumbered.get(0) + " was signed this season and needs a car number first");
        for(long teamId : seatsByTeam.keySet()){
            Team team = activeTeam(teamId);
            if(season.trackFor(team.getSeriesId(), round).isEmpty())
                throw new IllegalArgumentException(series(team.getSeriesId()).getName() + " has no race in round " + round);
        }

        // Build every lineup and find who stands in where
        Map<Long, Lineup> built = new LinkedHashMap<>();
        Map<Long, Long> lineupTeamOf = new HashMap<>();
        Map<Long, Long> standingInFor = new HashMap<>();
        for(Team team : racing){
            List<OptionalLong> seats = seatsByTeam.get(team.getId());
            Series teamSeries = series(team.getSeriesId());
            if(seats == null)
                throw new IllegalArgumentException("Team " + team.getId() + " has no lineup for round " + round);
            Optional<Long> extra = enduranceDriverOf(team.getId(), year, round);
            int expected = teamSeries.seatsPerTeam() + (extra.isPresent() ? 1 : 0);
            if(seats.size() != expected)
                throw new IllegalArgumentException("A " + teamSeries.getName() + " lineup needs exactly " + expected + " seats"
                    + (extra.isPresent() ? " (its seats plus its endurance driver's)" : ""));
            Lineup lineup = new Lineup(lineups.size() + built.size(), year, round, team.getId(), seats);
            for(int seat = 0; seat < teamSeries.seatsPerTeam(); seat++){
                if(seats.get(seat).isEmpty())
                    continue;
                long driverId = seats.get(seat).getAsLong();
                activeDriver(driverId);
                if(lineupTeamOf.put(driverId, team.getId()) != null)
                    throw new IllegalArgumentException("Driver " + driverId + " is in more than one lineup for round " + round);
                Optional<SeatContract> raceSeat = raceContractOf(driverId, year, round);
                if(raceSeat.isEmpty() || raceSeat.get().getTeamId() != team.getId())
                    standingInFor.put(driverId, team.getId());
            }
            built.put(team.getId(), lineup);
        }
        // Endurance seats: the driver takes it when free (main series not racing, not absent,
        // not standing in anywhere this weekend); otherwise it stays empty
        for(Lineup lineup : built.values()){
            Optional<Long> extra = enduranceDriverOf(lineup.getTeamId(), year, round);
            if(extra.isEmpty())
                continue;
            OptionalLong last = lineup.getSeats().get(lineup.getSeats().size() - 1);
            boolean free = enduranceDriverAvailable(extra.get(), year, round) && !lineupTeamOf.containsKey(extra.get());
            if(!last.equals(free ? OptionalLong.of(extra.get()) : OptionalLong.empty()))
                throw new IllegalArgumentException(free ? "Driver " + extra.get() + " is free this weekend, so they join the team's first car"
                    : "The endurance seat is empty this weekend: driver " + extra.get() + " races elsewhere or is absent");
            if(free)
                lineupTeamOf.put(extra.get(), lineup.getTeamId());
        }

        for(Lineup lineup : built.values()){
            long teamId = lineup.getTeamId();
            Team team = team(teamId);
            Optional<Long> extra = enduranceDriverOf(teamId, year, round);
            for(long driverId : lineup.drivers()){
                if(extra.isPresent() && extra.get() == driverId)
                    continue;
                Optional<Absence> absence = absenceCovering(driverId, year, round);
                if(absence.isPresent() && absence.get().getReason().isMedical())
                    throw new IllegalArgumentException("Driver " + driverId + " is absent (" + absence.get().getReason().getDisplayName() + ")");
                if(absence.isPresent() && absence.get().getTeamId().equals(OptionalLong.of(teamId)))
                    throw new IllegalArgumentException("Driver " + driverId + " has been called up away from this team");
                if(!standingInFor.containsKey(driverId))
                    continue;
                boolean reserve = isReserveOf(driverId, teamId, year, round) && canStandIn(driverId, teamId, year, round, true);
                boolean academy = academyOf(driverId, year).filter(a -> a.getOrganizationId() == team.getOrganizationId()).isPresent();
                if(!reserve && !academy)
                    throw new IllegalArgumentException("Driver " + driverId + " has no race contract with team " + teamId + ", is not its usable reserve and is not in its organization's academy");
                if(isBarred(driverId, team.getSeriesId()))
                    throw new IllegalArgumentException("Driver " + driverId + " is a champion barred from " + series(team.getSeriesId()).getName());
                if(!mayRaceIn(driverId, team.getSeriesId()))   // 1.3.1
                    throw new IllegalArgumentException("Driver " + driverId + " isn't eligible to race in " + series(team.getSeriesId()).getName() + ", so can't stand in there");
                Optional<SeatContract> raceSeat = raceContractOf(driverId, year, round);
                if(raceSeat.isPresent()){
                    long ownTeamId = raceSeat.get().getTeamId();
                    boolean ownTeamRaces = season.trackFor(team(ownTeamId).getSeriesId(), round).isPresent();
                    boolean calledUp = absence.isPresent() && absence.get().getTeamId().equals(OptionalLong.of(ownTeamId));
                    if(ownTeamRaces && !calledUp)
                        throw new IllegalArgumentException("Driver " + driverId + " races for team " + ownTeamId + " this round; a call-up must be recorded first");
                    if(ownTeamRaces && team(ownTeamId).getOrganizationId() != team.getOrganizationId())
                        throw new IllegalArgumentException("Driver " + driverId + " races for team " + ownTeamId + " this round, so only a team in the same organization can call them up");
                }
            }
            List<Long> contracted = raceDriversOf(teamId, year, round);
            for(long driverId : contracted){
                Optional<Absence> absence = absenceCovering(driverId, year, round);
                boolean excused = absence.isPresent() && (absence.get().getReason().isMedical() || absence.get().getTeamId().equals(OptionalLong.of(teamId)));
                if(!excused && !lineup.contains(driverId))
                    throw new IllegalArgumentException("Driver " + driverId + " is under contract and available, so they must race");
            }
            Lineup mainSeats = extra.isEmpty() ? lineup : new Lineup(lineup.getId(), year, round, teamId, lineup.getSeats().subList(0, series(team.getSeriesId()).seatsPerTeam()));
            checkStandInOrder(mainSeats, team, contracted, standingInFor, year, round);
        }

        for(Absence absence : absences.values())
            if(absence.getReason() == AbsenceReason.CALL_UP && absence.covers(year, round) && !standingInFor.containsKey(absence.getDriverId()))
                throw new IllegalArgumentException("Driver " + absence.getDriverId() + " was called up but is not standing in for anyone in round " + round);

        for(Lineup lineup : built.values()){
            lineups.put(lineup.getId(), lineup);
            lineupByTeam.put(new RoundKey(year, round, lineup.getTeamId()), lineup);
            for(long driverId : lineup.drivers())
                lineupByDriver.put(new RoundKey(year, round, driverId), lineup);
        }
        return List.copyOf(built.values());
    }

    private boolean isReserveOf(long driverId, long teamId, int year, int round){
        return reserveContractOf(driverId, year, round).filter(c -> c.getTeamId() == teamId).isPresent();
    }

    // Reserves first, then academy drivers by highest rating, then an empty seat
    private void checkStandInOrder(Lineup lineup, Team team, List<Long> contracted, Map<Long, Long> standingInFor, int year, int round){
        if(playerRuns(StaffArea.LINEUPS, team.getOrganizationId()))
            return;   // 2.0: the owner chooses
        long teamId = team.getId();
        Predicate<Long> free = driverId -> {
            Long elsewhere = standingInFor.get(driverId);
            return elsewhere == null || elsewhere == teamId;
        };
        List<Long> reserves = reservesOf(teamId, year, round).stream().filter(free).filter(d -> canStandIn(d, teamId, year, round, true)).toList();
        List<Long> academy = academyMembers(team.getOrganizationId(), year).stream().filter(free)
            .filter(d -> !reserves.contains(d) && canStandIn(d, teamId, year, round, false)).toList();
        List<Long> unusedReserves = reserves.stream().filter(d -> !lineup.contains(d)).toList();
        List<Long> academyStandIns = lineup.drivers().stream().filter(d -> standingInFor.containsKey(d) && !isReserveOf(d, teamId, year, round)).toList();
        if(!unusedReserves.isEmpty() && (!academyStandIns.isEmpty() || lineup.emptySeatCount() > 0))
            throw new IllegalArgumentException("Team " + teamId + " must call up its reserve, driver " + unusedReserves.get(0) + ", first");
        List<Long> unusedAcademy = academy.stream().filter(d -> !lineup.contains(d)).toList();
        if(!unusedAcademy.isEmpty() && lineup.emptySeatCount() > 0)
            throw new IllegalArgumentException("Team " + teamId + " must use academy driver " + unusedAcademy.get(0) + " before leaving a seat empty");
        for(long standIn : academyStandIns)
            for(long other : unusedAcademy)
                if(driver(other).getRating() > driver(standIn).getRating())
                    throw new IllegalArgumentException("Team " + teamId + " must use its best available academy driver: driver " + other + " is rated above driver " + standIn);
    }

    // Stores the next round's race for a series after validating it against the
    // calendar, the lineups, the season's rating snapshot, Rules and the scoring system
    public RaceResult addRaceResult(long seriesId, List<RaceEntry> entries){
        return addRaceResult(seriesId, entries, RaceConditions.CLEAR);
    }

    public RaceResult addRaceResult(long seriesId, List<RaceEntry> entries, RaceConditions conditions){
        int round = requireRacingRound("Recording a race");
        Season season = latestSeason();
        int year = season.getYear();
        Series raceSeries = series(seriesId);
        OptionalLong trackId = season.trackFor(seriesId, round);
        if(trackId.isEmpty())
            throw new IllegalArgumentException(raceSeries.getName() + " has no race in round " + round);
        if(resultBySeries.containsKey(new RoundKey(year, round, seriesId)))
            throw new IllegalArgumentException(raceSeries.getName() + " round " + round + " already has a result");
        Track track = track(trackId.getAsLong());
        ScoringSystem scoring = scoringFor(seriesId, year, round);
        RaceFormat format = season.formatFor(seriesId, round);
        int totalLaps = totalLapsFor(seriesId, year, round);
        double distanceKm = (double) totalLaps * track.getLengthMetres(year) / 1000.0;
        Map<Long, Long> lineupDrivers = new HashMap<>();
        for(Team team : activeTeamsIn(seriesId)){
            Lineup lineup = lineupByTeam.get(new RoundKey(year, round, team.getId()));
            if(lineup == null)
                throw new IllegalArgumentException("Team " + team.getId() + " has no lineup for round " + round);
            for(long driverId : lineup.drivers())
                lineupDrivers.put(driverId, team.getId());
        }
        for(GuestEntry guest : guestEntries(seriesId, year, round))
            lineupDrivers.put(guest.driverId(), guest.teamId());
        List<Integer> stageEnds = stageEndLaps(seriesId, year, round);
        RaceResult result = new RaceResult(raceResults.size(), year, round, seriesId, track.getId(), scoring.getId(), totalLaps, stageEnds, entries, conditions,
            format.sprint(), format.reversedGrid());
        Map<Long, Integer> stagePointsDue = stageEnds.isEmpty() ? Map.of() : checkStages(result, scoring);
        Map<Long, Long> entryDrivers = new HashMap<>();
        for(RaceEntry entry : result.getEntries())
            entryDrivers.put(entry.driverId(), entry.teamId());
        if(!entryDrivers.equals(lineupDrivers))
            throw new IllegalArgumentException("Entries must be exactly the drivers and teams in the round's lineups");
        checkCars(result, raceSeries, year, round);

        RaceRules raceRules = rules.race();
        TrackType type = track.getTrackType(year);
        RaceStrategy strategy = strategyFor(seriesId, year, round).orElse(null);
        java.util.Set<Long> bumped = bumpedDrivers(result, raceSeries);
        checkConditions(result, raceSeries, type);
        double risk = rules.events().riskFactor(conditions, totalLaps);
        int mostLapsLed = mostLapsLed(result.getEntries());
        for(RaceEntry entry : result.getEntries()){
            long driverId = entry.driverId();
            double driverRating = season.startingDriverRating(driverId).orElseThrow(() -> new IllegalStateException("Driver " + driverId + " has no starting rating"));
            TeamRatingSnapshot teamRating = carRating(season, entry.teamId(), raceSeries.getId());
            if(entry.driverRating() != driverRating || entry.driverTrackAdjustment() != driver(driverId).getTrackAdjustments().getAdjustment(type)
                    || entry.teamRating() != teamRating.rating() || entry.teamTrackAdjustment() != teamRating.trackAdjustments().getAdjustment(type))
                throw new IllegalArgumentException("Driver " + driverId + "'s entry must use the season's starting ratings and this track type's adjustments");
            if(!raceRules.isValidRoll(entry.qualifyingRoll()))
                throw new IllegalArgumentException("Qualifying rolls must be between 1 and " + raceRules.dieSides());
            boolean dnq = raceRules.isDnq(entry.qualifyingRoll()) || bumped.contains(driverId);
            if(dnq != (entry.status() == FinishStatus.DNQ))
                throw new IllegalArgumentException("Driver " + driverId + (raceRules.isDnq(entry.qualifyingRoll()) ? "'s qualifying roll is a DNQ" : bumped.contains(driverId) ? " is too slow to make the grid" : "'s qualifying roll is not a DNQ"));
            double effective = carEffectiveRating(result, entry);
            if(!scoreMatches(entry.qualifyingScore(), raceRules.scoreRoll(entry.qualifyingRoll()) * effective))
                throw new IllegalArgumentException("Driver " + driverId + "'s qualifying score must be roll × effective rating");
            if(!dnq){
                int raceRoll = entry.raceRoll().getAsInt();
                if(!raceRules.isValidRoll(raceRoll))
                    throw new IllegalArgumentException("Race rolls must be between 1 and " + raceRules.dieSides());
                FinishStatus due = raceRules.statusFor(raceRoll, distanceKm, teamRating.breakdownFactor() * risk);
                if(due != entry.status())
                    throw new IllegalArgumentException("Driver " + driverId + "'s race roll of " + raceRoll + " gives " + due.getDisplayName());
                checkStints(entry, season.tyresFor(seriesId), conditions);
                if((entry.status() == FinishStatus.FINISHED || entry.status() == FinishStatus.DSQ) && season.tyresFor(seriesId).filter(t -> !t.allows(entry.stints(), totalLaps)).isPresent())
                    throw new IllegalArgumentException("Driver " + driverId + " has to use two kinds of dry tyre");
                boolean ranTheRace = entry.status() == FinishStatus.FINISHED || entry.status() == FinishStatus.DSQ;
                checkRestarts(entry, ranTheRace ? conditions.restarts(totalLaps).size() : 0);
                double expectedScore = ranTheRace && !conditions.isPlain() ? entry.raceScore().getAsDouble()   // checked below, all together
                    : RaceStrategy.raceScore(raceRules, strategy, entry.stints(), raceRoll, ranTheRace, teamRating.tyreWear(), effective, entry.gridBonusPercent().getAsDouble());
                if(!scoreMatches(entry.raceScore().getAsDouble(), expectedScore))
                    throw new IllegalArgumentException("Driver " + driverId + "'s race score must be roll × effective rating plus the grid bonus, less its tyre and pit stop costs");
            }
            int stagePoints = stagePointsDue.getOrDefault(driverId, 0);
            if(entry.stagePoints() != stagePoints)
                throw new IllegalArgumentException("Driver " + driverId + " should have " + stagePoints + " stage points");
            int expectedPoints = (entry.status().isClassified() ? scoring.pointsForPosition(entry.position().getAsInt()) : 0)
                + (entry.pole() ? scoring.getPoleBonus() : 0) + (entry.fastestLap() ? scoring.getFastestLapBonus() : 0) + stagePoints
                + scoring.extraPoints(entry.gridPosition(), entry.status() == FinishStatus.DSQ ? OptionalInt.empty() : entry.lapsLed(), mostLapsLed);
            if(entry.points() != expectedPoints)
                throw new IllegalArgumentException("Driver " + driverId + " should have " + expectedPoints + " points");
        }
        if(!conditions.isPlain()){
            Map<Long, Double> due = runScores(result, strategy);
            for(RaceEntry entry : result.carLeads())
                if(due.containsKey(entry.driverId()) && !scoreMatches(entry.raceScore().getAsDouble(), due.get(entry.driverId())))
                    throw new IllegalArgumentException("Driver " + entry.driverId() + "'s race score must follow from the race's laps, weather and safety cars");
        }
        if(stageEnds.isEmpty())
            checkGridBonuses(result.carLeads());
        checkFastestLap(result, scoring);
        checkLapsLed(result, scoring);

        raceResults.put(result.getId(), result);
        resultBySeries.put(new RoundKey(year, round, seriesId), result);
        return result;
    }

    // 2.1: in a race whose scoring counts laps led, every starter has the laps it led, as
    // the race unfolded (see RaceStory); a crew shares its car's. Otherwise nobody has any.
    private void checkLapsLed(RaceResult result, ScoringSystem scoring){
        Map<Long, Integer> due = scoring.countsLapsLed() ? lapsLed(result) : Map.of();
        for(RaceEntry entry : result.getEntries()){
            OptionalInt expected = due.containsKey(entry.driverId()) ? OptionalInt.of(due.get(entry.driverId())) : OptionalInt.empty();
            if(!entry.lapsLed().equals(expected))
                throw new IllegalArgumentException("Driver " + entry.driverId() + " should have " + (expected.isPresent() ? expected.getAsInt() + " laps led" : "no laps led recorded"));
        }
    }

    // The most laps any car led (0 when none is recorded)
    private static int mostLapsLed(List<RaceEntry> entries){
        return entries.stream().mapToInt(e -> e.lapsLed().orElse(0)).max().orElse(0);
    }

    // 2.1: each starter's laps led, before the race is recorded: what addRaceResult will expect
    public Map<Long, Integer> lapsLed(long seriesId, List<RaceEntry> entries, RaceConditions conditions){
        int round = requireRacingRound("Counting laps led");
        Season season = latestSeason();
        int year = season.getYear();
        Series raceSeries = series(seriesId);
        long trackId = season.trackFor(seriesId, round).orElseThrow(() -> new IllegalArgumentException(raceSeries.getName() + " has no race in round " + round));
        int totalLaps = totalLapsFor(seriesId, year, round);
        RaceFormat format = season.formatFor(seriesId, round);
        return lapsLed(new RaceResult(raceResults.size(), year, round, seriesId, trackId, scoringFor(seriesId, year, round).getId(), totalLaps,
            stageEndLaps(seriesId, year, round), entries, conditions, format.sprint(), format.reversedGrid()));
    }

    // The laps a season's race's stages end on: none in a sprint (2.1)
    public List<Integer> stageEndLaps(long seriesId, int year, int round){
        return season(year).isSprint(seriesId, round) ? List.of() : Series.stageEndLaps(series(seriesId).getStages(), totalLapsFor(seriesId, year, round));
    }

    private Map<Long, Integer> lapsLed(RaceResult result){
        RaceStory story = storyOf(result);
        Map<Long, Integer> byCar = new HashMap<>();
        for(int lap = 1; lap <= result.getTotalLaps(); lap++){
            RaceStory.Line leader = story.leader(lap);
            if(leader != null)
                byCar.merge(leader.entry().driverId(), 1, Integer::sum);
        }
        Map<Long, Integer> led = new HashMap<>();
        for(RaceEntry lead : result.carLeads())
            if(lead.gridPosition().isPresent())
                for(RaceEntry member : result.crewOf(lead))
                    led.put(member.driverId(), byCar.getOrDefault(lead.driverId(), 0));
        return led;
    }

    // Scores may be rounded to 2 decimals by the engine
    private static boolean scoreMatches(double actual, double expected){
        return Math.abs(actual - expected) <= 0.005 + 1e-9;
    }

    // Grid bonus from Rules: the maximum on pole, falling in equal steps to 0 for the last starter
    // A race with stages: who was running at each stage's end (finishers and the disqualified
    // throughout, a DNF up to the lap it retired on), each stage ordered by stage roll ×
    // effective rating × (1 + bonus), the bonus coming from the qualifying grid for stage 1
    // and from the previous stage's order afterwards (scaled up as the laps run out), and
    // the run to the finish starting from the last stage's order. Returns each driver's
    // stage points; the disqualified forfeit theirs.
    private Map<Long, Integer> checkStages(RaceResult result, ScoringSystem scoring){
        RaceRules raceRules = rules.race();
        List<Integer> ends = result.getStageEndLaps();
        int total = result.getTotalLaps();
        List<RaceEntry> entries = result.carLeads();   // one per car; crews share stage results
        int starters = (int) entries.stream().filter(e -> e.gridPosition().isPresent()).count();
        Map<Long, Integer> stagePoints = new HashMap<>();
        Map<Long, Integer> previous = new HashMap<>();   // position at the previous stage's end
        int previousCount = starters;
        for(RaceEntry e : entries)
            if(e.gridPosition().isPresent())
                previous.put(e.driverId(), e.gridPosition().getAsInt());
        for(int k = 0; k < ends.size(); k++){
            int stage = k;
            List<RaceEntry> running = new ArrayList<>();
            for(RaceEntry e : entries){
                if(e.status() == FinishStatus.DNQ)
                    continue;
                boolean isRunning = runningAtLap(e, ends.get(k));
                if(isRunning != (e.stagePositions().get(k) > 0))
                    throw new IllegalArgumentException("Driver " + e.driverId() + (isRunning ? " was" : " wasn't") + " running at the end of stage " + (k + 1));
                if(isRunning){
                    if(!raceRules.isValidRoll(e.stageRolls().get(k)))
                        throw new IllegalArgumentException("Stage rolls must be between 1 and " + raceRules.dieSides());
                    running.add(e);
                }
            }
            running.sort(Comparator.comparingInt(e -> e.stagePositions().get(stage)));
            int lapsRemaining = total - (k == 0 ? 0 : ends.get(k - 1));
            double lastScore = Double.MAX_VALUE;
            Map<Long, Integer> positions = new HashMap<>();
            for(int i = 0; i < running.size(); i++){
                RaceEntry e = running.get(i);
                if(e.stagePositions().get(k) != i + 1)
                    throw new IllegalArgumentException("Stage " + (k + 1) + " positions must run from 1 without gaps");
                double bonus = raceRules.stageBonusPercent(previous.get(e.driverId()), previousCount, total, lapsRemaining);
                double score = Math.round(rules.race().scoreRoll(e.stageRolls().get(k)) * carEffectiveRating(result, e) * (1 + bonus / 100.0) * 100.0) / 100.0;
                if(score > lastScore + 1e-9)
                    throw new IllegalArgumentException("Stage " + (k + 1) + " must be ordered by stage score");
                lastScore = score;
                positions.put(e.driverId(), i + 1);
                if(e.status() != FinishStatus.DSQ)
                    for(RaceEntry member : result.crewOf(e))
                        stagePoints.merge(member.driverId(), scoring.stagePointsForPosition(i + 1), Integer::sum);
            }
            previous = positions;
            previousCount = running.size();
        }
        int lastEnd = ends.get(ends.size() - 1);
        for(RaceEntry e : entries)
            if(e.gridPosition().isPresent()){
                Integer position = previous.get(e.driverId());
                double expected = position == null ? 0 : raceRules.stageBonusPercent(position, previousCount, total, total - lastEnd);
                if(Math.abs(e.gridBonusPercent().getAsDouble() - expected) > 1e-9)
                    throw new IllegalArgumentException("Driver " + e.driverId() + " restarts for the finish with a " + expected + "% bonus");
            }
        return stagePoints;
    }

    // With guests, more cars may enter than the normal grid (cars per team × maximum teams):
    // the slowest qualifiers who didn't roll a DNQ miss the race. Ties at the cut follow the
    // stored grid (a drawn order); the crews of bumped cars are all out.
    private java.util.Set<Long> bumpedDrivers(RaceResult result, Series raceSeries){
        int cap = raceSeries.getCarsPerTeam() * raceSeries.getMaxTeams();
        List<RaceEntry> qualifiers = result.carLeads().stream()
            .filter(e -> rules.race().isValidRoll(e.qualifyingRoll()) && !rules.race().isDnq(e.qualifyingRoll())).toList();   // bad rolls are reported below
        java.util.Set<Long> bumped = new java.util.HashSet<>();
        if(qualifiers.size() <= cap)
            return bumped;
        List<RaceEntry> out = qualifiers.stream().filter(e -> e.status() == FinishStatus.DNQ).toList();
        List<RaceEntry> in = qualifiers.stream().filter(e -> e.status() != FinishStatus.DNQ).toList();
        if(out.size() != qualifiers.size() - cap)
            throw new IllegalArgumentException("With " + qualifiers.size() + " cars for " + cap + " places, the slowest " + (qualifiers.size() - cap) + " miss the race");
        double slowestIn = in.stream().mapToDouble(RaceEntry::qualifyingScore).min().orElse(Double.MAX_VALUE);
        for(RaceEntry e : out){
            if(e.qualifyingScore() > slowestIn + 1e-9)
                throw new IllegalArgumentException("Driver " + e.driverId() + " qualified fast enough to start");
            result.crewOf(e).forEach(member -> bumped.add(member.driverId()));
        }
        return bumped;
    }

    // A team's endurance driver this round, if it has signed one
    public Optional<Long> enduranceDriverOf(long teamId, int year, int round){
        return contractsOfTeam(teamId).stream().filter(c -> c.getType() == ContractType.ENDURANCE && c.isActiveIn(year, round)).map(SeatContract::getDriverId).findFirst();
    }

    // Free for an endurance seat this round: not absent, and their main series isn't racing
    public boolean enduranceDriverAvailable(long driverId, int year, int round){
        if(absenceCovering(driverId, year, round).isPresent())
            return false;
        Optional<SeatContract> main = raceContractOf(driverId, year, round);
        return main.isEmpty() || latestSeason().trackFor(team(main.get().getTeamId()).getSeriesId(), round).isEmpty()
            || !latestSeason().getCalendars().containsKey(team(main.get().getTeamId()).getSeriesId());
    }

    // The car a lineup seat belongs to: car k takes seats (k-1)·D to k·D-1; an endurance
    // driver's extra seat (after the team's seats) joins the first car
    public static int carOfSeat(int seat, Series series){
        return seat >= series.seatsPerTeam() ? 1 : seat / series.getDriversPerCar() + 1;
    }

    // Shared cars: each car's crew is the drivers in its seats of the team's lineup, in order
    // (car k takes seats (k-1)·D to k·D-1); without shared cars every entry is car 0
    private void checkCars(RaceResult result, Series raceSeries, int year, int round){
        int perCar = raceSeries.getDriversPerCar();
        for(RaceEntry entry : result.getEntries()){
            if(isGuest(entry.driverId(), year, round)){
                if(entry.car() != 0)
                    throw new IllegalArgumentException("A guest drives a car of their own");
                continue;
            }
            if(perCar == 1){
                if(entry.car() != 0)
                    throw new IllegalArgumentException(raceSeries.getName() + " has one driver per car");
                continue;
            }
            List<OptionalLong> seats = lineupByTeam.get(new RoundKey(year, round, entry.teamId())).getSeats();
            int seat = -1;
            for(int i = 0; i < seats.size(); i++)
                if(seats.get(i).isPresent() && seats.get(i).getAsLong() == entry.driverId())
                    seat = i;
            if(entry.car() != carOfSeat(seat, raceSeries))
                throw new IllegalArgumentException("Driver " + entry.driverId() + " is in car " + carOfSeat(seat, raceSeries) + " of their team");
        }
    }

    // A car's effective rating: its crew's average driver rating with their track adjustments,
    // plus the team's rating and adjustment (rounded to 2 decimals; a solo car is its driver's)
    static double carEffectiveRating(RaceResult result, RaceEntry entry){
        List<RaceEntry> crew = result.crewOf(entry);
        double drivers = crew.stream().mapToDouble(e -> e.driverRating() + e.driverTrackAdjustment()).average().getAsDouble();
        return Math.round((drivers + entry.teamRating() + entry.teamTrackAdjustment()) * 100.0) / 100.0;
    }

    // With pit stops everyone who ran a lap has stints, on the season's tyres; without them nobody has
    // The scores of the cars that ran the whole race, by driver
    private Map<Long, Double> runScores(RaceResult result, RaceStrategy strategy){
        List<RaceEntry> ran = result.carLeads().stream().filter(e -> e.status() == FinishStatus.FINISHED || e.status() == FinishStatus.DSQ).toList();
        Season season = season(result.getSeason());
        List<RaceRun.Car> cars = ran.stream().map(e -> new RaceRun.Car(carEffectiveRating(result, e),
            wetSkill(result.crewOf(e).stream().map(RaceEntry::driverId).toList()), e.gridBonusPercent().getAsDouble(),
            carRating(season, e.teamId(), result.getSeriesId()).tyreWear(), e.raceRoll().getAsInt(), e.stints(), e.restartRolls())).toList();
        double[] scores = RaceRun.scores(rules, result.getConditions(), strategy, result.getTotalLaps(), cars);
        Map<Long, Double> byDriver = new HashMap<>();
        for(int i = 0; i < scores.length; i++)
            byDriver.put(ran.get(i).driverId(), scores[i]);
        return byDriver;
    }

    // How a race unfolded, lap by lap (see RaceStory)
    public RaceStory storyOf(RaceResult result){
        Season season = season(result.getSeason());
        return new RaceStory(rules, result, strategyFor(result.getSeriesId(), result.getSeason(), result.getRound()).orElse(null),
            e -> new RaceStory.Pace(carEffectiveRating(result, e), wetSkill(result.crewOf(e).stream().map(RaceEntry::driverId).toList()),
                carRating(season, e.teamId(), result.getSeriesId()).tyreWear()));
    }

    // A crew's wet skill: the average of its drivers'
    public double wetSkill(List<Long> drivers){
        return drivers.stream().mapToDouble(d -> driver(d).getWetSkill()).average().orElse(0);
    }

    private void checkRestarts(RaceEntry entry, int due){
        if(entry.restartRolls().size() != due || entry.restartRolls().stream().anyMatch(r -> !rules.race().isValidRoll(r)))
            throw new IllegalArgumentException("Driver " + entry.driverId() + " needs a valid roll for each of " + due + " restarts");
    }

    private void checkConditions(RaceResult result, Series series, TrackType type){
        RaceConditions conditions = result.getConditions();
        if(conditions.isWet() && type == TrackType.OVAL)
            throw new IllegalArgumentException("Ovals wait for a dry track");
        if(!conditions.cautions().isEmpty() && !series.hasSafetyCars())
            throw new IllegalArgumentException(series.getName() + " has no safety cars");
        if(sharedConditions(series.getId(), result.getSeason(), result.getRound()).filter(shared -> !shared.equals(conditions)).isPresent())
            throw new IllegalArgumentException("Classes in one race share its weather and safety cars");
    }

    private void checkStints(RaceEntry entry, Optional<TyreSupply> tyres, RaceConditions conditions){
        boolean due = tyres.isPresent() && entry.lapsCompleted().getAsInt() > 0;
        if(due == entry.stints().isEmpty())
            throw new IllegalArgumentException("Driver " + entry.driverId() + (due ? " needs stints" : " can't have stints"));
        int lap = 0;
        for(int i = 0; i < entry.stints().size() - 1; i++){
            lap += entry.stints().get(i).laps();
            int end = lap;
            if(entry.stints().get(i).stopMillis() == 0 && conditions.cautions().stream().noneMatch(c -> c.red() && c.to() == end))
                throw new IllegalArgumentException("Driver " + entry.driverId() + "'s stops take time, except under a red flag");
        }
        for(Stint stint : entry.stints())
            if(stint.tyre() >= tyres.get().types().size() || !rules.race().isValidRoll(stint.roll()))
                throw new IllegalArgumentException("Driver " + entry.driverId() + "'s stints need one of the series' tyres and a valid roll");
    }

    // Finishers and the disqualified ran the whole race; a DNF ran until the lap it retired on
    private static boolean runningAtLap(RaceEntry e, int lap){
        return switch(e.status()){
            case FINISHED, DSQ -> true;
            case DNF_CLASSIFIED, DNF_NOT_CLASSIFIED -> e.lapsCompleted().getAsInt() >= lap;
            default -> false;
        };
    }

    private void checkGridBonuses(List<RaceEntry> entries){
        int starters = (int) entries.stream().filter(e -> e.gridPosition().isPresent()).count();
        for(RaceEntry entry : entries)
            if(entry.gridPosition().isPresent()){
                double expected = rules.race().gridBonusPercent(entry.gridPosition().getAsInt(), starters);
                if(Math.abs(entry.gridBonusPercent().getAsDouble() - expected) > 1e-9)
                    throw new IllegalArgumentException("Grid position " + entry.gridPosition().getAsInt() + " of " + starters + " gets a " + expected + "% grid bonus");
            }
    }

    // Fastest lap: highest race roll among eligible drivers, then highest effective
    // rating, then a random draw. A holder outside the cutoff means nobody gets it.
    // Per car: a shared car's tie-break rating is its crew's (see carEffectiveRating)
    private static void checkFastestLap(RaceResult result, ScoringSystem scoring){
        List<RaceEntry> entries = result.carLeads();
        java.util.function.ToDoubleFunction<RaceEntry> rating = e -> carEffectiveRating(result, e);
        List<RaceEntry> eligible = entries.stream().filter(e -> e.status().isEligibleForFastestLap()).toList();
        Optional<RaceEntry> holder = entries.stream().filter(RaceEntry::fastestLap).findFirst();
        if(eligible.isEmpty()){
            if(holder.isPresent())
                throw new IllegalArgumentException("Nobody is eligible for fastest lap");
            return;
        }
        int bestRoll = eligible.stream().mapToInt(RaceEntry::fastestLapRoll).max().getAsInt();
        double bestRating = eligible.stream().filter(e -> e.fastestLapRoll() == bestRoll).mapToDouble(rating).max().getAsDouble();
        List<RaceEntry> contenders = eligible.stream().filter(e -> e.fastestLapRoll() == bestRoll && rating.applyAsDouble(e) == bestRating).toList();
        if(holder.isPresent()){
            if(!contenders.contains(holder.get()))
                throw new IllegalArgumentException("Fastest lap goes to the highest race roll, then the highest effective rating");
            if(!scoring.isEligibleForFastestLap(holder.get().position().getAsInt()))
                throw new IllegalArgumentException("A fastest lap outside the cutoff means nobody gets it");
        }
        else if(contenders.stream().allMatch(e -> scoring.isEligibleForFastestLap(e.position().getAsInt())))
            throw new IllegalArgumentException("Somebody must have fastest lap");
    }

    // Closes the season once every round has run: final standings (ties after
    // countback settled by random draws) are stored and career stats are cached.
    public Season closeSeason(DiceRoller dice){
        requireInSeason("Closing a season");
        if(dice == null)
            throw new IllegalArgumentException("Dice roller must not be null");
        Season season = latestSeason();
        int year = season.getYear();
        if(completedRounds() < season.roundCount())
            throw new IllegalStateException("Round " + (completedRounds() + 1) + " of " + year + " has not finished");
        Map<Long, SeriesStandings> tables = new LinkedHashMap<>();
        for(long seriesId : season.getCalendars().keySet()){
            Optional<Playoffs.State> playoffs = playoffState(year, seriesId);
            List<Standing> drivers;
            if(playoffs.isPresent()){
                // Playoff drivers in playoff order, then everyone else by points (ties drawn)
                Map<Long, Integer> totals = new HashMap<>();
                List<List<Standing>> groups = driverTally(year, seriesId).groups();
                groups.forEach(g -> g.forEach(s -> totals.put(s.id(), s.points())));
                drivers = new ArrayList<>();
                for(long d : playoffs.get().order())
                    drivers.add(new Standing(d, totals.get(d)));
                java.util.Set<Long> inPlayoffs = new java.util.HashSet<>(playoffs.get().order());
                List<List<Standing>> rest = new ArrayList<>();
                for(List<Standing> group : groups){
                    List<Standing> outside = group.stream().filter(s -> !inPlayoffs.contains(s.id())).toList();
                    if(!outside.isEmpty())
                        rest.add(outside);
                }
                drivers.addAll(Standings.settle(rest, dice));
            }
            else
                drivers = Standings.settle(driverTally(year, seriesId).groups(), dice);
            boolean shared = series(seriesId).getDriversPerCar() > 1 && playoffs.isEmpty();
            tables.put(seriesId, new SeriesStandings(drivers, Standings.settle(teamTally(year, seriesId).groups(), dice), playoffs.isPresent(), shared));
        }
        season.close(tables);
        offseasonStep = 1;
        addToCareerCache(season);
        drivers.values().forEach(this::refreshStatus);
        return season;
    }

    // ---------------------------------------------------------------- standings and expectations

    // With playoffs under way: the playoff drivers in playoff order, then everyone else by points
    public List<RankedStanding> liveDriverStandings(long seriesId){
        requireInSeason("Live standings");
        latestSeason().calendarFor(seriesId);
        int year = latestSeason().getYear();
        List<List<Standing>> groups = driverTally(year, seriesId).groups();
        Optional<Playoffs.State> playoffs = playoffState(year, seriesId).filter(Playoffs.State::started);
        if(playoffs.isEmpty())
            return Standings.live(groups);
        Map<Long, Integer> totals = new HashMap<>();
        groups.forEach(g -> g.forEach(s -> totals.put(s.id(), s.points())));
        List<RankedStanding> table = new ArrayList<>();
        int position = 1;
        for(long d : playoffs.get().order())
            table.add(new RankedStanding(d, totals.getOrDefault(d, 0), position++));
        java.util.Set<Long> inPlayoffs = new java.util.HashSet<>(playoffs.get().order());
        List<List<Standing>> rest = new ArrayList<>();
        for(List<Standing> group : groups){
            List<Standing> outside = group.stream().filter(s -> !inPlayoffs.contains(s.id())).toList();
            if(!outside.isEmpty())
                rest.add(outside);
        }
        int offset = position - 1;
        for(RankedStanding s : Standings.live(rest))
            table.add(new RankedStanding(s.id(), s.points(), s.position() + offset));
        return List.copyOf(table);
    }

    // A season's playoffs in a series, worked out from its results; empty without playoffs
    public Optional<Playoffs.State> playoffState(int year, long seriesId){
        Season season = season(year);
        return season.playoffsFor(seriesId).map(format -> Playoffs.compute(format, resultsFor(year, seriesId), season.raceCount(seriesId)));
    }

    // Championship positions over the regular season only (ties share a place), for a
    // series with playoffs; the whole season otherwise. Underperformance, progression and
    // the market judge results on this.
    public Map<Long, Integer> regularSeasonPositions(int year, long seriesId){
        Season season = season(year);
        List<RaceResult> results = resultsFor(year, seriesId);
        Optional<PlayoffFormat> format = season.playoffsFor(seriesId);
        int regular = format.map(f -> season.raceCount(seriesId) - f.totalRaces()).orElse(results.size());
        Standings.Tally tally = new Standings.Tally();
        for(RaceResult result : results.subList(0, Math.min(regular, results.size())))
            for(RaceEntry entry : result.getEntries())
                tally.add(entry.driverId(), entry);
        Map<Long, Integer> positions = new LinkedHashMap<>();
        for(RankedStanding s : Standings.live(tally.groups()))
            positions.put(s.id(), s.position());
        return positions;
    }

    // Where a driver's results put them in a closed season's championship: the final table,
    // or the regular season for a series with playoffs (0 if not in it)
    public int resultPosition(long driverId, int year, long seriesId){
        Season season = season(year);
        if(season.playoffsFor(seriesId).isEmpty())
            return season.finalStandings(seriesId).map(t -> t.driverPosition(driverId)).orElse(0);
        return regularSeasonPositions(year, seriesId).getOrDefault(driverId, 0);
    }

    public List<RankedStanding> liveTeamStandings(long seriesId){
        requireInSeason("Live standings");
        latestSeason().calendarFor(seriesId);
        return Standings.live(teamTally(latestSeason().getYear(), seriesId).groups());
    }

    private Standings.Tally driverTally(int year, long seriesId){
        Standings.Tally tally = new Standings.Tally();
        for(RaceResult result : resultsFor(year, seriesId))
            for(RaceEntry entry : result.getEntries())
                tally.add(entry.driverId(), entry);
        return tally;
    }

    // Every team racing in the series is in the table, even with no points
    private Standings.Tally teamTally(int year, long seriesId){
        Standings.Tally tally = new Standings.Tally();
        for(Team team : activeTeamsIn(seriesId))
            tally.enter(team.getId());
        for(RaceResult result : resultsFor(year, seriesId))
            for(RaceEntry entry : result.carLeads())   // a shared car's points count once for the team
                tally.add(entry.teamId(), entry);
        return tally;
    }

    // Expected championship position of each driver racing in the series from round 1,
    // ranked by starting driver rating + starting team rating + both calendar-weighted
    // track adjustments. Equal strength shares a position. Ordered best first.
    public Map<Long, Integer> expectedPositions(int year, long seriesId){
        Season season = season(year);
        if(expectedMemo != null && season.isClosed()){
            String key = year + ":" + seriesId;
            Map<Long, Integer> kept = expectedMemo.get(key);
            if(kept == null){
                kept = computeExpectedPositions(season, year, seriesId);
                expectedMemo.put(key, kept);
            }
            return kept;
        }
        return computeExpectedPositions(season, year, seriesId);
    }

    // 1.3.1: while work runs, closed seasons' expected positions are worked out once each. Only for
    // work that changes nothing they depend on (race seats held at a closed season's first round,
    // drivers' track adjustments), such as contract endings and re-signing.
    private Map<String, Map<Long, Integer>> expectedMemo;

    public <T> T withSteadyExpectations(java.util.function.Supplier<T> work){
        if(expectedMemo != null)
            return work.get();
        expectedMemo = new HashMap<>();
        try{
            return work.get();
        }
        finally{
            expectedMemo = null;
        }
    }

    private Map<Long, Integer> computeExpectedPositions(Season season, int year, long seriesId){
        List<TrackType> calendar = season.calendarFor(seriesId).stream().map(id -> track(id).getTrackType(year)).toList();
        Map<Long, Long> strength = new HashMap<>();
        for(SeatContract contract : seatContracts.values()){
            if(contract.getType() != ContractType.RACE || !contract.isActiveIn(year, 1) || team(contract.getTeamId()).getSeriesId() != seriesId)
                continue;
            long driverId = contract.getDriverId();
            double driverRating = season.startingDriverRating(driverId).orElseThrow(() -> new IllegalStateException("Driver " + driverId + " has no starting rating"));
            TeamRatingSnapshot teamRating = carRating(season, contract.getTeamId(), seriesId);
            double total = driverRating + driver(driverId).getTrackAdjustments().calendarWeightedAdjustment(calendar)
                + teamRating.rating() + teamRating.trackAdjustments().calendarWeightedAdjustment(calendar);
            strength.put(driverId, Math.round(total * 1000.0));
        }
        List<Long> ranked = new ArrayList<>(strength.keySet());
        ranked.sort(Comparator.comparing((Long id) -> strength.get(id)).reversed().thenComparing(Comparator.naturalOrder()));
        Map<Long, Integer> positions = new LinkedHashMap<>();
        for(int i = 0; i < ranked.size(); i++){
            boolean tied = i > 0 && strength.get(ranked.get(i)).equals(strength.get(ranked.get(i - 1)));
            positions.put(ranked.get(i), tied ? positions.get(ranked.get(i - 1)) : i + 1);
        }
        return Collections.unmodifiableMap(positions);
    }

    // Championship places above expected (negative = below) in a closed season;
    // empty without an expected position or a place in the final table
    public OptionalInt placesVersusExpected(long driverId, int year){
        Season season = season(year);
        if(!season.isClosed())
            throw new IllegalStateException("Season " + year + " has not closed");
        for(long seriesId : season.getCalendars().keySet()){
            Integer expected = expectedPositions(year, seriesId).get(driverId);
            if(expected == null)
                continue;
            int actual = resultPosition(driverId, year, seriesId);
            return actual > 0 ? OptionalInt.of(expected - actual) : OptionalInt.empty();
        }
        return OptionalInt.empty();
    }

    // True if the driver finished the given closed season's championship at least
    // the Rules' number of places below expected
    public boolean underperformed(long driverId, int year){
        OptionalInt places = placesVersusExpected(driverId, year);
        return places.isPresent() && -places.getAsInt() >= rules.career().underperformancePlaces();
    }

    // Underperforming seasons in a row, counting back from the last closed season
    public int consecutiveUnderperformances(long driverId){
        driver(driverId);
        int count = 0;
        for(long id = seasons.size() - 1; id >= 0; id--){
            Season season = seasons.get(id);
            if(!season.isClosed())
                continue;
            if(!underperformed(driverId, season.getYear()))
                break;
            count++;
        }
        return count;
    }

    // 1.2: once a driver has held a race seat at a tier of a pyramid, they never sign a race
    // seat at a lower tier of that pyramid; 1.3: and once they've held a tier-1 seat anywhere,
    // never one below tier 1 in any pyramid (the junior series are for drivers on their way
    // up). Stand-in starts, guest entries and endurance seats don't count; contracts already
    // held stand.
    // 1.3: and the discipline rules (Discipline.acceptsDriversFrom): karting feeds everything,
    // nobody goes back to karts, and cars and motorbikes don't mix. The tier rules only compare
    // seats in the same discipline.
    public boolean mayRaceIn(long driverId, long seriesId){
        Series target = series(seriesId);
        return openToGender(driverId, seriesId) && raceSeatAbove(driverId, target).isEmpty() && otherDiscipline(driverId, seriesId).isEmpty();
    }

    // A race seat the driver has held in a series whose discipline keeps them out of this one
    public Optional<Series> otherDiscipline(long driverId, long seriesId){
        Discipline target = discipline(seriesId);
        for(SeatContract c : contractsOfDriver(driverId))
            if(c.getType() == ContractType.RACE && !target.acceptsDriversFrom(discipline(team(c.getTeamId()).getSeriesId())))
                return Optional.of(series(team(c.getTeamId()).getSeriesId()));
        return Optional.empty();
    }

    private Optional<Series> raceSeatAbove(long driverId, Series target){
        for(SeatContract c : contractsOfDriver(driverId)){
            if(c.getType() != ContractType.RACE)
                continue;
            Series held = series(team(c.getTeamId()).getSeriesId());
            if(discipline(held.getId()) != discipline(target.getId()))
                continue;   // 1.3: across disciplines, otherDiscipline decides
            if(held.getPyramidId() == target.getPyramidId() && held.getTier() < target.getTier())
                return Optional.of(held);
            if(held.getTier() == 1 && target.getTier() > 1)
                return Optional.of(held);
        }
        return Optional.empty();
    }

    // A champion of a tier-2 or lower series is barred from that tier and every lower tier of the same pyramid
    public boolean isBarred(long driverId, long seriesId){
        Series target = series(seriesId);
        for(long wonId : titlesByDriver.getOrDefault(driverId, List.of())){
            Series won = series(wonId);
            if(won.getTier() >= 2 && won.getPyramidId() == target.getPyramidId() && target.getTier() >= won.getTier())
                return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- money

    // Debt threshold of a team: its series' size
    public long debtThreshold(long teamId){
        return seriesSize(team(teamId).getSeriesId());
    }

    // 2.0: what decides every amount in a series (EconomyRules)
    public long seriesSize(long seriesId){
        Series s = series(seriesId);
        return rules.economy().seriesSize(pyramid(s.getPyramidId()).getPrestige(), s.getTier(), s.isSpec());
    }

    // 2.0: what a team can pay its drivers in a season and break even, if it finishes halfway
    // between the middle of its series and where it finished last
    public long payRoom(long teamId){
        Team team = team(teamId);
        Series s = series(team.getSeriesId());
        int count = activeTeamsIn(s.getId()).size();
        double middle = (count + 1) / 2.0, place = middle;
        Optional<Season> last = seasons.values().stream().filter(Season::isClosed).max(Comparator.comparingInt(Season::getYear));
        if(last.isPresent()){
            Optional<Integer> finish = last.get().finalStandings(s.getId()).filter(f -> team.getFirstSeason() <= last.get().getYear()).map(f -> f.teamPosition(teamId));
            if(finish.isPresent())
                place = (middle + Math.min(finish.get(), count)) / 2;
        }
        long engineersPay = player == null ? 0 : engineers.salaries(teamId, signingYear());
        return Math.max(0, rules.economy().payRoom(seriesSize(s.getId()), s.getTier(), s.getCarsPerTeam(), place, count) - engineersPay);
    }

    // Settles an organization's season in step 1. Everything follows from the rules,
    // the standings and the contracts except the random sponsorship, which the
    // caller rolls for each team that raced (at most the Rules' share). The net
    // result goes into the balance and the record is stored.
    public OrganizationFinances settleSeasonFinances(long organizationId, Map<Long, Long> randomSponsorship){
        requireStep(1, "Settling season finances");
        Organization organization = organization(organizationId);
        if(!organization.isActive())
            throw new IllegalStateException("Organization " + organizationId + " is inactive");
        Season season = latestSeason();
        int year = season.getYear();
        if(financesFor(organizationId, year).isPresent())
            throw new IllegalStateException("Organization " + organizationId + " has already settled " + year);
        if(randomSponsorship == null)
            throw new IllegalArgumentException("Random sponsorship must not be null");
        List<Team> raced = teamsOf(organizationId).stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE && t.getFirstSeason() <= year).toList();
        if(!randomSponsorship.keySet().equals(raced.stream().map(Team::getId).collect(java.util.stream.Collectors.toSet())))
            throw new IllegalArgumentException("Random sponsorship is needed for exactly the organization's teams that raced in " + year);
        List<TeamFinances> lines = new ArrayList<>();
        for(Team team : raced){
            long random = randomSponsorship.get(team.getId());
            long maximum = maxRandomSponsorship(team.getId(), year);
            if(random < 0 || random > maximum)
                throw new IllegalArgumentException("Team " + team.getId() + "'s random sponsorship must be between 0 and $" + maximum);
            lines.add(teamFinances(team, season, random));
        }
        long subsidiesPaid = 0;
        for(SeatContract contract : seatContracts.values())
            if(contract.getSubsidy().filter(sub -> sub.organizationId() == organizationId).isPresent())
                subsidiesPaid = Math.addExact(subsidiesPaid, share(inSeason(contract, year) ? contract.subsidyFor(year) : 0, contract, season));
        OrganizationFinances draft = new OrganizationFinances(finances.size(), organizationId, year, lines, subsidiesPaid, 0, powertrainFinances(organizationId, season));
        organization.adjustBalance(draft.net());
        OrganizationFinances record = new OrganizationFinances(draft.id(), organizationId, year, lines, subsidiesPaid, organization.getBalance(), draft.powertrains());
        finances.put(record.id(), record);
        return record;
    }

    // The powertrain a team raced in a season; none in a spec series
    private Optional<Powertrain> powertrainRaced(Team team, Season season){
        if(season.specShareFor(team.getSeriesId()).isPresent())
            return Optional.empty();
        return season.startingTeamRating(team.getId()).map(TeamRatingSnapshot::powertrainId).map(this::powertrain);
    }

    // What each powertrain the organization built for the season earned and cost it
    private List<PowertrainFinances> powertrainFinances(long organizationId, Season season){
        Map<Long, List<Team>> racing = new java.util.TreeMap<>();
        for(Team team : teams.values())
            powertrainRaced(team, season).filter(p -> p.getOrganizationId().filter(o -> o == organizationId).isPresent())
                .ifPresent(p -> racing.computeIfAbsent(p.getId(), k -> new ArrayList<>()).add(team));
        List<PowertrainFinances> lines = new ArrayList<>();
        racing.forEach((id, users) -> {
            long threshold = debtThreshold(users.get(0).getId());   // the same for the whole series
            int customers = (int) users.stream().filter(t -> t.getOrganizationId() != organizationId).count();
            lines.add(new PowertrainFinances(id, percent(threshold, rules.car().makerPayment()), customers,
                Math.multiplyExact(percent(threshold, rules.car().powertrainPrice()), (long) customers), percent(threshold, rules.car().powertrainCost())));
        });
        return lines;
    }

    // The most random sponsorship a team can receive for a season
    public long maxRandomSponsorship(long teamId, int year){
        Team team = team(teamId);
        Season season = season(year);
        if(!season.isClosed())
            throw new IllegalStateException("Season " + year + " has not closed");
        long threshold = debtThreshold(teamId);
        long base = tierIncome(team, threshold) + rules.economy().prizeMoney(threshold, teamPlace(team, season), season.finalStandings(team.getSeriesId()).get().teams().size());
        return percent(base, rules.economy().maxRandomSponsorship());
    }

    private long tierIncome(Team team, long threshold){
        Series series = series(team.getSeriesId());
        return rules.economy().tierIncome(threshold, series.getTier(), series.getCarsPerTeam());
    }

    private TeamFinances teamFinances(Team team, Season season, long randomSponsorship){
        EconomyRules economy = rules.economy();
        int year = season.getYear();
        long threshold = debtThreshold(team.getId());
        int place = teamPlace(team, season);
        int teamCount = season.finalStandings(team.getSeriesId()).get().teams().size();
        long tierIncome = tierIncome(team, threshold);
        long prize = economy.prizeMoney(threshold, place, teamCount);
        long base = tierIncome + prize;
        boolean payDriver = contractsOfTeam(team.getId()).stream().anyMatch(c -> c.isPayDriver() && share(1_000_000, c, season) > 0);
        double resultsShare = teamCount == 1 ? 1.0 : (double) (teamCount - place) / (teamCount - 1);
        long salaries = 0;
        long subsidies = 0;
        for(SeatContract contract : contractsOfTeam(team.getId())){
            salaries = Math.addExact(salaries, share(inSeason(contract, year) ? contract.salaryFor(year) : 0, contract, season));
            boolean payerActive = contract.getSubsidy().map(sub -> organization(sub.organizationId()).isActive()).orElse(false);
            if(payerActive)
                subsidies = Math.addExact(subsidies, share(inSeason(contract, year) ? contract.subsidyFor(year) : 0, contract, season));
        }
        Optional<Powertrain> powertrain = powertrainRaced(team, season);
        long price = percent(threshold, rules.car().powertrainPrice());
        long running = economy.runningCosts(threshold, series(team.getSeriesId()).getCarsPerTeam());
        if(powertrain.isPresent())
            running = Math.max(0, running - price);   // 2.0: powertrains are paid for on their own now
        boolean bought = powertrain.filter(p -> p.getOrganizationId().filter(o -> o == team.getOrganizationId()).isEmpty()).isPresent();
        return new TeamFinances(team.getId(), tierIncome, prize, percent(base, economy.guaranteedSponsorship()),
            payDriver ? percent(base, economy.payDriverSponsorship()) : 0, percent(base, economy.maxResultsSponsorship() * resultsShare),
            randomSponsorship, salaries, subsidies, running, bought ? price : 0, engineers.salaries(team.getId(), year));
    }

    private static boolean inSeason(SeatContract contract, int year){
        return contract.getStartSeason() <= year && contract.getEndSeason() >= year;
    }

    private static int teamPlace(Team team, Season season){
        return season.finalStandings(team.getSeriesId()).get().teamPosition(team.getId());
    }

    // An amount for the share of the contract team's races the contract covered that season
    private long share(long amount, SeatContract contract, Season season){
        int year = season.getYear();
        if(amount == 0 || contract.getStartSeason() > year || contract.getEndSeason() < year)
            return 0;
        long seriesId = team(contract.getTeamId()).getSeriesId();
        if(!season.getCalendars().containsKey(seriesId))
            return 0;
        int races = season.raceCount(seriesId);
        int covered = 0;
        for(int round : season.weekendsFor(seriesId))   // the series' race weekends
            if(contract.isActiveIn(year, round))
                covered++;
        return java.math.BigDecimal.valueOf(amount).multiply(java.math.BigDecimal.valueOf(covered))
            .divide(java.math.BigDecimal.valueOf(races), 0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    private static long percent(long amount, double share){
        return java.math.BigDecimal.valueOf(amount).multiply(java.math.BigDecimal.valueOf(share)).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    public Optional<OrganizationFinances> financesFor(long organizationId, int year){
        return finances.values().stream().filter(f -> f.organizationId() == organizationId && f.season() == year).findFirst();
    }

    // An organization's settled seasons, oldest first
    public List<OrganizationFinances> financesOf(long organizationId){
        organization(organizationId);
        return finances.values().stream().filter(f -> f.organizationId() == organizationId).toList();
    }

    public Collection<OrganizationFinances> allFinances(){
        return Collections.unmodifiableCollection(finances.values());
    }

    // Salaries already committed for the upcoming season: the organization's teams'
    // contracts net of subsidies received, plus subsidies it pays elsewhere
    public long committedSalaries(long organizationId){
        return committedSalaries(organizationId, signingYear(), signingRound());
    }

    private long committedSalaries(long organizationId, int year, int round){
        organization(organizationId);
        long committed = 0;
        for(SeatContract contract : seatContracts.values()){
            if(!contract.isActiveIn(year, round))
                continue;
            boolean ownTeam = team(contract.getTeamId()).getOrganizationId() == organizationId;
            boolean subsidized = contract.getSubsidy().map(sub -> organization(sub.organizationId()).isActive()).orElse(false);
            boolean paysSubsidy = subsidized && contract.getSubsidy().get().organizationId() == organizationId;
            if(ownTeam)
                committed = Math.addExact(committed, contract.salaryFor(year) - (subsidized && !paysSubsidy ? contract.subsidyFor(year) : 0));   // 2.1: in full at a team it bought
            else if(paysSubsidy)
                committed = Math.addExact(committed, contract.subsidyFor(year));
        }
        if(player != null)
            for(Team team : activeTeamsOf(organizationId))
                committed = Math.addExact(committed, engineers.salaries(team.getId(), year));
        return committed;
    }

    // Balance minus salaries already committed for the upcoming season
    public long usableBudget(long organizationId){
        return organization(organizationId).getBalance() - committedSalaries(organizationId);
    }

    // Sum of the organization's active teams' thresholds
    public long organizationDebtThreshold(long organizationId){
        long total = 0;
        for(Team team : activeTeamsOf(organizationId))
            total = Math.addExact(total, debtThreshold(team.getId()));
        return total;
    }

    public long minimumSalary(long teamId){
        return rules.economy().minimumSalary(debtThreshold(teamId), series(team(teamId).getSeriesId()).seatsPerTeam());   // per seat
    }

    // ---------------------------------------------------------------- career stats

    // Closed seasons from the cache plus the season in progress
    public CareerStats careerStats(long driverId){
        driver(driverId);
        CareerStats stats = careerCache.getOrDefault(driverId, CareerStats.NONE);
        if(phase() == Phase.IN_SEASON)
            for(RaceResult result : raceResults.values())
                if(result.getSeason() == latestSeason().getYear())
                    for(RaceEntry entry : result.getEntries())
                        if(entry.driverId() == driverId)
                            stats = stats.plus(entry, result.isSprint());
        return stats;
    }

    private void addToCareerCache(Season season){
        for(RaceResult result : raceResults.values())
            if(result.getSeason() == season.getYear())
                for(RaceEntry entry : result.getEntries())
                    careerCache.merge(entry.driverId(), CareerStats.NONE.plus(entry, result.isSprint()), CareerStats::plus);
        for(long seriesId : season.getCalendars().keySet()){
            SeriesStandings table = season.finalStandings(seriesId).get();
            for(long champion : table.driverChampions()){
                careerCache.merge(champion, CareerStats.NONE.plusChampionship(), CareerStats::plus);
                titlesByDriver.computeIfAbsent(champion, k -> new ArrayList<>()).add(seriesId);
            }
        }
    }

    // ---------------------------------------------------------------- contract helpers

    // Contract spans as comparable points: (season, round) packed into a long
    private static long point(int season, int round){
        return ((long) season << 32) + round;
    }
    private static long startOf(SeatContract contract){
        return point(contract.getStartSeason(), contract.getStartRound());
    }
    private static long endOf(SeatContract contract){
        return contract.isTerminated() ? point(contract.getTerminatedSeason(), contract.getTerminatedLastRound()) : point(contract.getEndSeason(), Integer.MAX_VALUE);
    }
    private static long absenceStart(Absence absence){
        return point(absence.getStartSeason(), absence.getStartRound());
    }
    private static long absenceEnd(Absence absence){
        return point(absence.getEndSeason(), absence.getEndRound());
    }

    // Empty spans (a contract ended before it began) overlap nothing
    private static boolean overlaps(long start1, long end1, long start2, long end2){
        return start1 <= end1 && start2 <= end2 && start1 <= end2 && start2 <= end1;
    }

    // True if adding a contract spanning start..end would put more than limit contracts
    // of `others` plus itself in force at once. The most at once is always reached at a start.
    private static boolean exceeds(List<SeatContract> others, long start, long end, int limit){
        List<Long> checkpoints = new ArrayList<>();
        checkpoints.add(start);
        for(SeatContract other : others)
            if(startOf(other) > start && startOf(other) <= end)
                checkpoints.add(startOf(other));
        for(long checkpoint : checkpoints){
            int count = 1;
            for(SeatContract other : others)
                if(startOf(other) <= checkpoint && checkpoint <= endOf(other))
                    count++;
            if(count > limit)
                return true;
        }
        return false;
    }

    // True if the driver held a race seat at any point of that season
    public boolean hadRaceSeat(long driverId, int year){
        return contractsOfDriver(driverId).stream().anyMatch(c -> c.getType() == ContractType.RACE
            && overlaps(point(year, 1), point(year, Integer.MAX_VALUE), startOf(c), endOf(c)));
    }

    // Active drivers are those with a race seat now: the next round during a season,
    // round 1 of the upcoming season between seasons
    private void refreshStatus(Driver driver){
        if(driver.getStatus() == DriverStatus.RETIRED)
            return;
        int year;
        int round;
        if(phase() == Phase.IN_SEASON){
            year = latestSeason().getYear();
            round = completedRounds() + 1;
        }
        else{
            year = upcomingYear();
            round = 1;
        }
        driver.changeStatus(raceContractOf(driver.getId(), year, round).isPresent() ? DriverStatus.ACTIVE : DriverStatus.FREE_AGENT);
    }

    // ---------------------------------------------------------------- saving and loading

    // The world's stored facts, for WorldStore
    WorldSave toSave(){
        List<WorldSave.PyramidSave> pyramidSaves = pyramids.values().stream().map(p -> new WorldSave.PyramidSave(
            p.getID(), p.getName(), p.getPrestige(), p.getAbbreviation(), p.getEarlierNames())).toList();
        List<WorldSave.ScoringSystemSave> scoringSaves = scoringSystems.values().stream().map(s -> new WorldSave.ScoringSystemSave(
            s.getId(), s.getName(), s.getRacePoints(), s.getPoleBonus(), s.getFastestLapBonus(), s.getFastestLapCutoff(), s.getStagePoints(),
            s.getQualifyingPoints().isEmpty() ? null : s.getQualifyingPoints(), s.getLedLapBonus() == 0 ? null : s.getLedLapBonus(), s.getMostLapsLedBonus() == 0 ? null : s.getMostLapsLedBonus())).toList();
        List<WorldSave.SeriesSave> seriesSaves = series.values().stream().map(s -> new WorldSave.SeriesSave(
            s.getId(), s.getName(), s.getPyramidId(), s.getTier(), s.getCarsPerTeam(), s.getMinTeams(), s.getMaxTeams(), s.getScoringSystemId(), s.getAbbreviation(),
            s.getRaceLength().kind(), s.getRaceLength().value(), s.getEarlierNames(), s.getStages(), s.getPlayoffs().orElse(null),
            s.getHostSeriesId().orElse(null), s.getClassName().orElse(null), s.getPaceOffset(), s.getDriversPerCar(), s.getSpecShare().orElse(null),
            s.getDiscipline() == Discipline.CAR ? null : s.getDiscipline(), s.isElectric() ? Boolean.TRUE : null, s.getTyres().orElse(null), s.hasSafetyCars() ? null : Boolean.FALSE, s.isWomenOnly() ? Boolean.TRUE : null, s.isSpecLocked() ? Boolean.TRUE : null)).toList();
        List<WorldSave.TrackSave> trackSaves = tracks.values().stream().map(t -> new WorldSave.TrackSave(
            t.getId(), t.getOwnName(), t.getCountry(), t.getTrackType(), t.getLengthMetres(),
            t.getEarlierNames().isEmpty() ? null : t.getEarlierNames(), t.getEarlierLayouts().isEmpty() ? null : t.getEarlierLayouts(),
            t.getDiscipline() == Discipline.CAR ? null : t.getDiscipline(), t.isLayout() ? t.getMain().getId() : null, t.getLayoutName().orElse(null), t.ownRainChance())).toList();
        List<WorldSave.OrganizationSave> organizationSaves = organizations.values().stream().map(o -> new WorldSave.OrganizationSave(
            o.getId(), o.getName(), o.getStatus(), o.getFoundedSeason(), o.getInactiveSeason(), o.getManagementStyle(), o.getBalance(), o.getLastStyleChangeSeason(), o.getEarlierNames())).toList();
        List<WorldSave.TeamSave> teamSaves = teams.values().stream().map(t -> new WorldSave.TeamSave(
            t.getId(), t.getName(), t.getSeriesId(), t.getOrganizationId(), t.getStatus(), t.getNationality(), t.getFirstSeason(), t.getFoldedSeason(),
            t.getRating(), t.getTrackAdjustments().getAdjustment(TrackType.OVAL), t.getTrackAdjustments().getAdjustment(TrackType.STREET), t.getEarlierNames(),
            t.isShutDown() ? Boolean.TRUE : null, t.getCarParts().aerodynamics(), t.getCarParts().chassis(), t.getCarParts().reliability(), t.getPowertrainId().orElse(null), t.getPitCrew(),
            t.getFacilities() == TeamRatingSnapshot.AVERAGE_CREW ? null : t.getFacilities(), t.getEarlierNationalities().isEmpty() ? null : t.getEarlierNationalities())).toList();
        List<WorldSave.DriverSave> driverSaves = drivers.values().stream().map(d -> new WorldSave.DriverSave(
            d.getId(), d.getName(), d.getYearOfBirth(), d.getNationality(), d.getGender(), d.getRating(), d.getDebutSeason(),
            d.getStatus() == DriverStatus.RETIRED ? Integer.valueOf(d.getRetiredSeason()) : null,
            d.getTrackAdjustments().getAdjustment(TrackType.OVAL), d.getTrackAdjustments().getAdjustment(TrackType.STREET), d.isProdigy(), d.getCode())).toList();
        List<WorldSave.SeatContractSave> contractSaves = seatContracts.values().stream().map(c -> new WorldSave.SeatContractSave(
            c.getId(), c.getDriverId(), c.getTeamId(), c.getType(), c.getStartSeason(), c.getStartRound(), c.getEndSeason(), c.getSalaries(),
            c.isPayDriver(), c.hasReleaseClause(),
            c.getSubsidy().map(SeatContract.Subsidy::organizationId).orElse(null), c.getSubsidy().map(SeatContract.Subsidy::amounts).orElse(null),
            c.isTerminated() ? Integer.valueOf(c.getTerminatedSeason()) : null, c.isTerminated() ? Integer.valueOf(c.getTerminatedLastRound()) : null,
            c.getEndReason().orElse(null))).toList();
        List<WorldSave.AcademyContractSave> academySaves = academyContracts.values().stream().map(a -> new WorldSave.AcademyContractSave(
            a.getId(), a.getDriverId(), a.getOrganizationId(), a.getJoinedSeason(),
            a.hasExited() ? Integer.valueOf(a.getExitSeason()) : null, a.getExitReason().orElse(null))).toList();
        List<WorldSave.AbsenceSave> absenceSaves = absences.values().stream().map(a -> new WorldSave.AbsenceSave(
            a.getId(), a.getDriverId(), a.getTeamId().isPresent() ? Long.valueOf(a.getTeamId().getAsLong()) : null,
            a.getStartSeason(), a.getStartRound(), a.getEndSeason(), a.getEndRound(), a.getReason())).toList();
        List<WorldSave.LineupSave> lineupSaves = lineups.values().stream().map(l -> new WorldSave.LineupSave(
            l.getId(), l.getSeason(), l.getRound(), l.getTeamId(),
            l.getSeats().stream().map(seat -> seat.isPresent() ? Long.valueOf(seat.getAsLong()) : null).collect(java.util.stream.Collectors.toList()))).toList();
        List<WorldSave.RaceResultSave> resultSaves = raceResults.values().stream().map(r -> new WorldSave.RaceResultSave(
            r.getId(), r.getSeason(), r.getRound(), r.getSeriesId(), r.getTrackId(), r.getScoringSystemId(), r.getTotalLaps(),
            r.getEntries().stream().map(World::entrySave).toList(), r.getStageEndLaps(),
            r.getConditions().equals(RaceConditions.CLEAR) ? null : r.getConditions(), r.isSprint() ? Boolean.TRUE : null, r.getReversedGrid() == 0 ? null : r.getReversedGrid())).toList();
        List<WorldSave.SeasonSave> seasonSaves = seasons.values().stream().map(World::seasonSave).toList();
        List<WorldSave.CalendarSave> upcoming = upcomingCalendars == null ? null
            : upcomingCalendars.entrySet().stream().map(c -> new WorldSave.CalendarSave(c.getKey(), c.getValue(), upcomingWeekends.get(c.getKey()),
                List.copyOf(upcomingGuestRaces.getOrDefault(c.getKey(), java.util.Set.of())),
                upcomingWeeks.getOrDefault(c.getKey(), upcomingWeekends.get(c.getKey())).equals(upcomingWeekends.get(c.getKey())) ? null : upcomingWeeks.get(c.getKey()),
                null, null, formatSaves(upcomingFormats.get(c.getKey())))).toList();
        List<WorldSave.RaceLengthSave> upcomingLengths = upcomingCalendars == null ? null : lengthSaves(upcomingRaceLengths);
        List<OrganizationFinances> financeSaves = List.copyOf(finances.values());
        List<WorldSave.CarNumberSave> numberSaves = carNumbers.values().stream().map(n -> new WorldSave.CarNumberSave(
            n.getId(), n.getSeason(), n.getSeriesId(), n.getDriverId(), n.getNumber())).toList();
        return new WorldSave(WorldSave.FORMAT, firstYear, rules, offseasonStep, upcoming, upcomingLengths, newTeamPlan == null ? null : List.copyOf(newTeamPlan), financeSaves, pyramidSaves, scoringSaves, seriesSaves, trackSaves, organizationSaves,
            teamSaves, driverSaves, contractSaves, academySaves, absenceSaves, lineupSaves, resultSaves, seasonSaves, numberSaves,
            guestEntries.values().stream().map(g -> new WorldSave.GuestEntrySave(g.id(), g.season(), g.round(), g.seriesId(), g.teamId(), g.driverId())).toList(),
            raceNameSaves(),
            powertrains.values().stream().map(p -> new WorldSave.PowertrainSave(p.getId(), p.getSeriesId(), p.getOrganizationId().orElse(null), p.isElectric(), p.getFirstSeason(),
                p.isActive() ? null : p.getLastSeason(), p.getPerformance(), p.getReliability())).toList(),
            engineers.toSave(),
            owners.toSave(),
            player == null ? null : new WorldSave.PlayerSave(player.getOwnerId(), player.getStyle(), player.isReadyMade(), player.isRetired(), player.getStartingMoney().orElse(null),
                player.getAreas().stream().sorted().toList(), new LinkedHashMap<>(player.getStandIns()), List.copyOf(player.getResting()), player.getAcademyTargets(),
                new LinkedHashMap<>(player.getReserveTargets()), player.getEngineersRefused().isEmpty() ? null : List.copyOf(player.getEngineersRefused()),
                player.getSaleOffer().orElse(null), player.getEarlierOwners().isEmpty() ? null : player.getEarlierOwners(), player.getAcademyAsked().orElse(null)),
            offerRefusals.isEmpty() ? null : List.copyOf(offerRefusals.values()),
            driverMarket, buyouts.isEmpty() ? null : List.copyOf(buyouts), development.toSave(), votes.toSave(), getTeamSales().isEmpty() ? null : getTeamSales(),
            phase() == Phase.SETUP ? setupCalendarDraft : null, pastOffers.isEmpty() ? null : List.copyOf(pastOffers));
    }

    // Started seasons' named races, then the upcoming calendars' (their season hasn't started)
    private List<WorldSave.RaceNameSave> raceNameSaves(){
        List<WorldSave.RaceNameSave> list = new ArrayList<>();
        raceNames.entrySet().stream()
            .sorted(Comparator.comparingInt((Map.Entry<RoundKey, String> e) -> e.getKey().season()).thenComparingLong(e -> e.getKey().id()).thenComparingInt(e -> e.getKey().round()))
            .forEach(e -> list.add(new WorldSave.RaceNameSave(e.getKey().season(), e.getKey().id(), e.getKey().round(), e.getValue())));
        if(upcomingCalendars != null){
            int year = upcomingYear();
            upcomingRaceNames.forEach((seriesId, rounds) -> rounds.forEach((round, name) -> list.add(new WorldSave.RaceNameSave(year, seriesId, round, name))));
        }
        return list;
    }

    private static WorldSave.RaceEntrySave entrySave(RaceEntry e){
        return new WorldSave.RaceEntrySave(e.driverId(), e.teamId(), e.driverRating(), e.driverTrackAdjustment(), e.teamRating(), e.teamTrackAdjustment(),
            e.qualifyingRoll(), e.qualifyingScore(), boxed(e.gridPosition()), boxed(e.raceRoll()),
            e.gridBonusPercent().isPresent() ? Double.valueOf(e.gridBonusPercent().getAsDouble()) : null,
            e.raceScore().isPresent() ? Double.valueOf(e.raceScore().getAsDouble()) : null,
            boxed(e.lapsCompleted()), e.raceTimeMillis().isPresent() ? Long.valueOf(e.raceTimeMillis().getAsLong()) : null,
            e.status(), boxed(e.position()), e.points(), e.pole(), e.fastestLap(), e.stageRolls(), e.stagePositions(), e.stagePoints(), e.car(),
            e.stints().isEmpty() ? null : e.stints().stream().flatMap(s -> java.util.stream.Stream.of(s.tyre(), s.laps(), s.roll(), s.stopMillis())).toList(),
            e.restartRolls().isEmpty() ? null : e.restartRolls(), boxed(e.lapsLed()));
    }

    private static Integer boxed(OptionalInt value){
        return value.isPresent() ? Integer.valueOf(value.getAsInt()) : null;
    }

    private static List<WorldSave.RaceFormatSave> formatSaves(Map<Integer, RaceFormat> formats){
        if(formats == null || formats.isEmpty())
            return null;
        return formats.entrySet().stream().map(f -> new WorldSave.RaceFormatSave(f.getKey(), f.getValue().sprint() ? Boolean.TRUE : null,
            f.getValue().reversedGrid() == 0 ? null : f.getValue().reversedGrid(),
            f.getValue().scoringSystemId().isPresent() ? Long.valueOf(f.getValue().scoringSystemId().getAsLong()) : null)).toList();
    }

    private Map<Integer, RaceFormat> formatsFrom(List<WorldSave.RaceFormatSave> saves){
        Map<Integer, RaceFormat> formats = new java.util.TreeMap<>();
        if(saves != null)
            for(WorldSave.RaceFormatSave f : saves){
                if(f.scoringSystemId() != null)
                    scoringSystem(f.scoringSystemId());
                formats.put(f.round(), new RaceFormat(Boolean.TRUE.equals(f.sprint()), f.reversedGrid() == null ? 0 : f.reversedGrid(),
                    f.scoringSystemId() == null ? OptionalLong.empty() : OptionalLong.of(f.scoringSystemId())));
            }
        return formats;
    }

    private static WorldSave.SeasonSave seasonSave(Season s){
        List<WorldSave.CalendarSave> calendars = s.getCalendars().entrySet().stream()
            .map(c -> new WorldSave.CalendarSave(c.getKey(), c.getValue(), s.weekendsFor(c.getKey()), List.copyOf(s.getGuestRaces().getOrDefault(c.getKey(), java.util.Set.of())),
                s.weeksFor(c.getKey()).equals(s.weekendsFor(c.getKey())) ? null : s.weeksFor(c.getKey()), s.specShareFor(c.getKey()).orElse(null), s.tyresFor(c.getKey()).orElse(null),
                formatSaves(s.getFormats().get(c.getKey())))).toList();
        List<WorldSave.DriverRatingSave> driverRatings = s.getDriverRatings().entrySet().stream()
            .map(r -> new WorldSave.DriverRatingSave(r.getKey(), r.getValue())).toList();
        List<WorldSave.TeamRatingSave> teamRatings = s.getTeamRatings().entrySet().stream()
            .map(r -> new WorldSave.TeamRatingSave(r.getKey(), r.getValue().rating(),
                r.getValue().trackAdjustments().getAdjustment(TrackType.OVAL), r.getValue().trackAdjustments().getAdjustment(TrackType.STREET),
                r.getValue().breakdownFactor() == 1 ? null : r.getValue().breakdownFactor(), r.getValue().powertrainId(),
                r.getValue().tyreWear() == 1 ? null : r.getValue().tyreWear(), r.getValue().pitCrew() == TeamRatingSnapshot.AVERAGE_CREW ? null : r.getValue().pitCrew())).toList();
        List<WorldSave.StandingsSave> standings = null;
        if(s.isClosed())
            standings = s.getCalendars().keySet().stream().map(id -> {
                SeriesStandings table = s.finalStandings(id).get();
                return new WorldSave.StandingsSave(id, table.drivers(), table.teams(), table.playoffs(), table.sharedChampions());
            }).toList();
        List<WorldSave.PlayoffSave> playoffs = s.getPlayoffs().entrySet().stream().map(p -> new WorldSave.PlayoffSave(p.getKey(), p.getValue())).toList();
        return new WorldSave.SeasonSave(s.getId(), s.getYear(), calendars, driverRatings, teamRatings, standings, lengthSaves(s.getRaceLengths()), playoffs);
    }

    private static List<WorldSave.RaceLengthSave> lengthSaves(Map<Long, Map<Integer, RaceLength>> lengths){
        List<WorldSave.RaceLengthSave> saves = new ArrayList<>();
        lengths.forEach((seriesId, rounds) -> rounds.forEach((round, length) ->
            saves.add(new WorldSave.RaceLengthSave(seriesId, round, length.kind(), length.value()))));
        return saves;
    }

    private static Map<Long, Map<Integer, RaceLength>> loadLengths(List<WorldSave.RaceLengthSave> saves){
        Map<Long, Map<Integer, RaceLength>> lengths = new LinkedHashMap<>();
        if(saves != null)
            for(WorldSave.RaceLengthSave r : saves)
                if(lengths.computeIfAbsent(r.seriesId(), k -> new LinkedHashMap<>()).put(r.round(), new RaceLength(r.kind(), r.value())) != null)
                    throw new IllegalArgumentException("Series " + r.seriesId() + " round " + r.round() + " has two race lengths");
        return lengths;
    }

    // Rebuilds a world from a save. IDs must run from 0 without gaps and every
    // reference must exist; model constructors check basic sanity. Rules are not
    // re-checked, so a world stays loadable after its rules change.
    static World restore(WorldSave save){
        if(save == null || save.rules() == null)
            throw new IllegalArgumentException("Save has no rules");
        World world = new World(save.rules(), save.firstYear());
        world.restoreFrom(save);
        return world;
    }

    private void restoreFrom(WorldSave save){
        for(WorldSave.PyramidSave p : save.pyramids()){
            if(p.id() < 0 || (!pyramids.isEmpty() && p.id() <= java.util.Collections.max(pyramids.keySet())))
                throw new IllegalArgumentException("Saved pyramid IDs must rise (found " + p.id() + ")");   // gaps are removed pyramids (1.3)
            Pyramid pyramid = new Pyramid(p.id(), p.name(), p.prestige());
            pyramid.restoreEarlierNames(p.earlierNames());
            pyramid.changeAbbreviation(p.abbreviation());
            if(pyramidAbbreviations(-1).contains(p.abbreviation()))
                throw new IllegalArgumentException("Pyramid abbreviation " + p.abbreviation() + " is used twice");
            pyramids.put(p.id(), pyramid);
        }
        for(WorldSave.ScoringSystemSave s : save.scoringSystems()){
            checkSavedId(s.id(), scoringSystems.size(), "scoring system");
            scoringSystems.put(s.id(), new ScoringSystem(s.id(), s.name(), s.racePoints(), s.poleBonus(), s.fastestLapBonus(), s.fastestLapCutoff(),
                s.stagePoints() == null ? List.of() : s.stagePoints(), s.qualifyingPoints() == null ? List.of() : s.qualifyingPoints(),
                s.ledLapBonus() == null ? 0 : s.ledLapBonus(), s.mostLapsLedBonus() == null ? 0 : s.mostLapsLedBonus()));
        }
        for(WorldSave.SeriesSave s : save.series()){
            checkSavedId(s.id(), series.size(), "series");
            pyramid(s.pyramidId());
            scoringSystem(s.scoringSystemId());
            Series loaded = new Series(s.id(), s.name(), s.pyramidId(), s.tier(), s.carsPerTeam(), s.minTeams(), s.maxTeams(), s.scoringSystemId(),
                new RaceLength(s.raceLengthKind(), s.raceLengthValue()));
            loaded.restoreEarlierNames(s.earlierNames());
            loaded.changeStages(Math.max(1, s.stages()));
            loaded.changeDriversPerCar(Math.max(1, s.driversPerCar()));
            loaded.changeSpec(s.specShare());
            loaded.changeSpecLock(Boolean.TRUE.equals(s.specLocked()));
            loaded.changeDiscipline(s.discipline());
            loaded.changeElectric(Boolean.TRUE.equals(s.electric()));
            loaded.changeWomenOnly(Boolean.TRUE.equals(s.womenOnly()));
            loaded.changeTyres(s.tyres());
            loaded.changeSafetyCars(!Boolean.FALSE.equals(s.safetyCars()));
            if(s.playoffs() != null)
                loaded.changePlayoffs(new PlayoffFormat(s.playoffs().qualifiers(), s.playoffs().rounds(), s.playoffs().finalRaces(), s.playoffs().finalRule(),
                    s.playoffs().winPoints(), s.playoffs().stageWinPoints(), s.playoffs().seedBonus()));   // re-checked
            loaded.changeAbbreviation(s.abbreviation());
            if(seriesAbbreviations(-1).contains(s.abbreviation()))
                throw new IllegalArgumentException("Series abbreviation " + s.abbreviation() + " is used twice");
            series.put(s.id(), loaded);
        }
        for(WorldSave.SeriesSave s : save.series()){
            Series loaded = series(s.id());
            if(s.hostSeriesId() != null){
                Series host = series(s.hostSeriesId());
                if(save.series().get((int) host.getId()).hostSeriesId() != null)
                    throw new IllegalArgumentException("Series " + s.id() + "'s host is itself a class");
                if(host.getPyramidId() != loaded.getPyramidId() || host.getTier() != loaded.getTier())
                    throw new IllegalArgumentException("Class " + s.id() + " must share its host's pyramid and tier");
                loaded.makeClassOf(host.getId(), s.className(), s.paceOffset());
            }
            else if(s.className() != null)
                loaded.nameClass(s.className());
        }
        for(WorldSave.TrackSave t : save.tracks()){
            if(t.id() < 0 || (!tracks.isEmpty() && t.id() <= java.util.Collections.max(tracks.keySet())))
                throw new IllegalArgumentException("Saved track IDs must rise (found " + t.id() + ")");   // gaps are removed tracks (1.3)
            Track loaded = new Track(t.id(), t.name(), t.country(), t.trackType(), t.lengthMetres());
            loaded.restoreHistory(t.earlierNames(), t.earlierLayouts());
            loaded.changeDiscipline(t.discipline());
            loaded.changeRainChance(t.rainChance());
            tracks.put(t.id(), loaded);
        }
        for(WorldSave.TrackSave t : save.tracks()){   // 1.4: layouts, once every track is there (a main track may come after)
            if(t.mainTrackId() == null)
                track(t.id()).nameLayout(t.layoutName());
            else if(t.mainTrackId() == t.id() || save.tracks().stream().anyMatch(m -> m.id() == t.mainTrackId() && m.mainTrackId() != null))
                throw new IllegalArgumentException("Saved track " + t.id() + " must be a layout of a main track");
            else
                track(t.id()).joinTo(track(t.mainTrackId()), t.layoutName());
        }
        for(WorldSave.OrganizationSave o : save.organizations()){
            checkSavedId(o.id(), organizations.size(), "organization");
            Organization organization = new Organization(o.id(), o.name(), o.status(), o.foundedSeason(), o.inactiveSeason(), o.managementStyle(), o.balance());
            organization.restoreLastStyleChangeSeason(o.lastStyleChangeSeason());
            organization.restoreEarlierNames(o.earlierNames());
            organizations.put(o.id(), organization);
        }
        if(save.powertrains() != null)   // null before 2.0
            for(WorldSave.PowertrainSave p : save.powertrains()){
                checkSavedId(p.id(), powertrains.size(), "powertrain");
                series(p.seriesId());
                if(p.organizationId() != null)
                    organization(p.organizationId());
                Powertrain loaded = new Powertrain(p.id(), p.seriesId(), p.organizationId(), p.electric(), p.firstSeason(), p.performance(), p.reliability());
                if(p.lastSeason() != null)
                    loaded.retire(p.lastSeason());
                powertrains.put(p.id(), loaded);
            }
        for(WorldSave.TeamSave t : save.teams()){
            checkSavedId(t.id(), teams.size(), "team");
            series(t.seriesId());
            organization(t.organizationId());
            if(t.status() == null)
                throw new IllegalArgumentException("Team " + t.id() + " has no status");
            Team loaded = new Team(t.name(), t.id(), t.seriesId(), t.organizationId(), t.status(), t.nationality(), t.firstSeason(), t.foldedSeason(),
                t.rating(), TrackAdjustments.ofCar(t.ovalAdjustment(), t.streetAdjustment()));
            if(t.aerodynamics() == null)
                buildCar(loaded);
            else{
                if(t.powertrainId() != null && powertrain(t.powertrainId()).getSeriesId() != t.seriesId())
                    throw new IllegalArgumentException("Team " + t.id() + "'s powertrain is from another series");
                loaded.changeCar(new CarParts(t.aerodynamics(), t.chassis(), t.reliability()), t.powertrainId());
            }
            if(t.pitCrew() != null)
                loaded.changePitCrew(t.pitCrew());
            if(t.facilities() != null)
                loaded.changeFacilities(t.facilities());
            loaded.restoreEarlierNames(t.earlierNames());
            loaded.restoreEarlierNationalities(t.earlierNationalities());
            loaded.restoreShutDown(Boolean.TRUE.equals(t.shutDown()));
            teams.put(t.id(), loaded);
        }
        if(save.setupCalendarDraft() != null && save.seasons().isEmpty())
            setupCalendarDraft = checkedDraft(save.setupCalendarDraft());
        if(save.teamSales() != null){
            Map<Long, List<TeamSale>> byTeam = new LinkedHashMap<>();
            for(TeamSale s : save.teamSales()){
                organization(s.fromOrganizationId());
                organization(s.toOrganizationId());
                byTeam.computeIfAbsent(s.teamId(), k -> new ArrayList<>()).add(s);
            }
            byTeam.forEach((t, list) -> team(t).restoreSales(list));
        }
        for(WorldSave.DriverSave d : save.drivers()){
            checkSavedId(d.id(), drivers.size(), "driver");
            boolean retired = d.retiredSeason() != null;
            Driver loaded = new Driver(d.name(), d.id(), d.yearOfBirth(), d.nationality(), d.gender(), retired ? DriverStatus.RETIRED : DriverStatus.FREE_AGENT,
                d.rating(), d.debutSeason(), retired ? d.retiredSeason() : 0, new TrackAdjustments(d.ovalAdjustment(), d.streetAdjustment()), d.prodigy());
            loaded.changeCode(d.code());
            if(!retired && activeDriverCodes(-1).contains(d.code()))
                throw new IllegalArgumentException("Driver code " + d.code() + " is used twice");
            drivers.put(d.id(), loaded);
        }
        for(WorldSave.SeatContractSave c : save.seatContracts()){
            checkSavedId(c.id(), seatContracts.size(), "seat contract");
            driver(c.driverId());
            team(c.teamId());
            Optional<SeatContract.Subsidy> subsidy = Optional.empty();
            if(c.subsidyOrganizationId() != null){
                organization(c.subsidyOrganizationId());
                subsidy = Optional.of(new SeatContract.Subsidy(c.subsidyOrganizationId(), c.subsidyAmounts()));
            }
            SeatContract contract = new SeatContract(c.id(), c.driverId(), c.teamId(), c.type(), c.startSeason(), c.startRound(), c.endSeason(),
                c.salaries(), c.payDriver(), c.releaseClause(), subsidy);
            if(c.endReason() != null)
                contract.terminate(c.terminatedSeason(), c.terminatedLastRound(), c.endReason());
            store(contract);
        }
        endSameTeamReserves();
        for(WorldSave.AcademyContractSave a : save.academyContracts()){
            checkSavedId(a.id(), academyContracts.size(), "academy contract");
            driver(a.driverId());
            organization(a.organizationId());
            AcademyContract place = new AcademyContract(a.id(), a.driverId(), a.organizationId(), a.joinedSeason());
            if(a.exitReason() != null)
                place.exit(a.exitSeason(), a.exitReason());
            store(place);
        }
        engineers.restore(save.engineers());   // null before 2.0
        owners.restore(save.owners());
        development.restore(save.development());   // null outside Organization mode
        votes.restore(save.votes());
        if(save.offerRefusals() != null)
            for(OfferRefusal r : save.offerRefusals()){
                driver(r.driverId());
                offerRefusals.put(r.driverId(), r);
            }
        if(save.buyouts() != null)
            for(Buyout b : save.buyouts()){
                driver(b.driverId());
                team(b.fromTeamId());
                team(b.toTeamId());
                buyouts.add(b);
            }
        if(save.pastOffers() != null)
            for(PastOffer o : save.pastOffers()){
                driver(o.driverId());
                team(o.teamId());
                if(o.otherTeamId() != null)
                    team(o.otherTeamId());
                pastOffers.add(o);
            }
        if(save.driverMarket() != null){
            for(DriverMarket.Bid b : java.util.stream.Stream.of(save.driverMarket().leading(), save.driverMarket().pending(), save.driverMarket().approaches().stream().map(DriverMarket.Approach::bid).toList()).flatMap(List::stream).toList()){
                driver(b.driverId());
                team(b.teamId());
            }
            driverMarket = save.driverMarket();
        }
        if(save.player() != null){
            owners.owner(save.player().ownerId());
            player = new Player(save.player().ownerId(), save.player().style(), save.player().readyMade(), save.player().retired(), save.player().startingMoney());
            if(save.votes() == null)
                player.run(StaffArea.VOTES, true);   // a test career from before votes
            if(save.player().areas() != null)
                save.player().areas().forEach(a -> player.run(a, true));
            if(save.player().standIns() != null)
                save.player().standIns().forEach((t, list) -> { team(t); list.forEach(this::driver); player.chooseStandIns(t, list); });
            if(save.player().resting() != null)
                save.player().resting().forEach(d -> { driver(d); player.rest(d, true); });
            if(save.player().academyTargets() != null){
                save.player().academyTargets().forEach(this::driver);
                player.chooseAcademyTargets(save.player().academyTargets());
            }
            if(save.player().academyAsked() != null){
                save.player().academyAsked().forEach(this::driver);
                player.academyAnswered(save.player().academyAsked());
            }
            if(save.player().reserveTargets() != null)
                save.player().reserveTargets().forEach((t, list) -> { team(t); list.forEach(this::driver); player.chooseReserves(t, list); });
            if(save.player().engineersRefused() != null)
                save.player().engineersRefused().forEach(e -> { engineers.engineer(e); player.engineerRefused(e); });
            if(save.player().saleOffer() != null){
                organization(save.player().saleOffer().organizationId());
                player.offered(save.player().saleOffer());
            }
            if(save.player().earlierOwners() != null){
                save.player().earlierOwners().forEach(owners::owner);
                player.wasBefore(save.player().earlierOwners());
            }
        }
        for(WorldSave.AbsenceSave a : save.absences()){
            checkSavedId(a.id(), absences.size(), "absence");
            driver(a.driverId());
            if(a.teamId() != null)
                team(a.teamId());
            store(new Absence(a.id(), a.driverId(), a.teamId() == null ? OptionalLong.empty() : OptionalLong.of(a.teamId()),
                a.startSeason(), a.startRound(), a.endSeason(), a.endRound(), a.reason()));
        }
        for(WorldSave.LineupSave l : save.lineups()){
            checkSavedId(l.id(), lineups.size(), "lineup");
            team(l.teamId());
            List<OptionalLong> seats = new ArrayList<>();
            for(Long seat : l.seats()){
                if(seat != null)
                    driver(seat);
                seats.add(seat == null ? OptionalLong.empty() : OptionalLong.of(seat));
            }
            Lineup lineup = new Lineup(l.id(), l.season(), l.round(), l.teamId(), seats);
            lineups.put(l.id(), lineup);
            lineupByTeam.put(new RoundKey(l.season(), l.round(), l.teamId()), lineup);
            for(long driverId : lineup.drivers())
                lineupByDriver.put(new RoundKey(l.season(), l.round(), driverId), lineup);
        }
        for(WorldSave.RaceResultSave r : save.raceResults()){
            checkSavedId(r.id(), raceResults.size(), "race result");
            series(r.seriesId());
            track(r.trackId());
            scoringSystem(r.scoringSystemId());
            List<RaceEntry> entries = new ArrayList<>();
            for(WorldSave.RaceEntrySave e : r.entries()){
                driver(e.driverId());
                team(e.teamId());
                entries.add(entryFrom(e));
            }
            RaceResult result = new RaceResult(r.id(), r.season(), r.round(), r.seriesId(), r.trackId(), r.scoringSystemId(), r.totalLaps(),
                r.stageEndLaps() == null ? List.of() : r.stageEndLaps(), entries, r.conditions(), Boolean.TRUE.equals(r.sprint()), r.reversedGrid() == null ? 0 : r.reversedGrid());
            raceResults.put(r.id(), result);
            resultBySeries.put(new RoundKey(r.season(), r.round(), r.seriesId()), result);
        }
        for(WorldSave.SeasonSave s : save.seasons()){
            checkSavedId(s.id(), seasons.size(), "season");
            if(s.year() != firstYear + s.id())
                throw new IllegalArgumentException("Season " + s.id() + " should be " + (firstYear + s.id()) + ", not " + s.year());
            if(!seasons.isEmpty() && !latestSeason().isClosed())
                throw new IllegalArgumentException("Season " + latestSeason().getYear() + " must close before the next one starts");
            Map<Long, List<Long>> calendars = new LinkedHashMap<>();
            Map<Long, List<Integer>> weekends = new LinkedHashMap<>();
            Map<Long, java.util.Set<Integer>> guests = new LinkedHashMap<>();
            Map<Long, List<Integer>> seasonWeeks = new LinkedHashMap<>();
            Map<Long, Double> specShares = new LinkedHashMap<>();
            Map<Long, TyreSupply> tyres = new LinkedHashMap<>();
            Map<Long, Map<Integer, RaceFormat>> formats = new LinkedHashMap<>();
            for(WorldSave.CalendarSave c : s.calendars()){
                if(c.formats() != null)
                    formats.put(c.seriesId(), formatsFrom(c.formats()));
                series(c.seriesId());
                c.trackIds().forEach(this::track);
                calendars.put(c.seriesId(), c.trackIds());
                if(c.weekends() != null)
                    weekends.put(c.seriesId(), c.weekends());
                if(c.openToGuests() != null)
                    guests.put(c.seriesId(), java.util.Set.copyOf(c.openToGuests()));
                if(c.weeks() != null)
                    seasonWeeks.put(c.seriesId(), c.weeks());
                if(c.specShare() != null)
                    specShares.put(c.seriesId(), c.specShare());
                if(c.tyres() != null)
                    tyres.put(c.seriesId(), c.tyres());
            }
            Map<Long, Double> driverRatings = new LinkedHashMap<>();
            for(WorldSave.DriverRatingSave r : s.driverRatings())
                driverRatings.put(driver(r.driverId()).getId(), r.rating());
            Map<Long, TeamRatingSnapshot> teamRatings = new LinkedHashMap<>();
            for(WorldSave.TeamRatingSave r : s.teamRatings())
                teamRatings.put(team(r.teamId()).getId(), new TeamRatingSnapshot(r.rating(), TrackAdjustments.ofCar(r.ovalAdjustment(), r.streetAdjustment()),
                    r.breakdownFactor() == null ? 1 : r.breakdownFactor(), r.powertrainId(), r.tyreWear() == null ? 1 : r.tyreWear(), r.pitCrew() == null ? TeamRatingSnapshot.AVERAGE_CREW : r.pitCrew()));
            Map<Long, PlayoffFormat> playoffs = new LinkedHashMap<>();
            if(s.playoffs() != null)
                for(WorldSave.PlayoffSave p : s.playoffs())
                    playoffs.put(p.seriesId(), new PlayoffFormat(p.format().qualifiers(), p.format().rounds(), p.format().finalRaces(), p.format().finalRule(),
                        p.format().winPoints(), p.format().stageWinPoints(), p.format().seedBonus()));
            Season season = new Season(s.id(), s.year(), calendars, driverRatings, teamRatings, loadLengths(s.raceLengths()), playoffs, weekends, guests, seasonWeeks, specShares);
            season.setTyres(tyres);
            season.setFormats(formats);
            if(s.finalStandings() != null){
                Map<Long, SeriesStandings> standings = new LinkedHashMap<>();
                for(WorldSave.StandingsSave table : s.finalStandings())
                    standings.put(table.seriesId(), new SeriesStandings(table.drivers(), table.teams(), table.playoffs(), table.sharedChampions()));
                season.close(standings);
                seasons.put(season.getId(), season);
                addToCareerCache(season);
            }
            else
                seasons.put(season.getId(), season);
        }
        if(save.finances() != null)
            for(OrganizationFinances record : save.finances()){
                checkSavedId(record.id(), finances.size(), "finance record");
                organization(record.organizationId());
                season(record.season());
                record.teams().forEach(t -> team(t.teamId()));
                finances.put(record.id(), record);
            }
        if(phase() == Phase.OFFSEASON ? save.offseasonStep() < 1 || save.offseasonStep() > OFFSEASON_STEPS : save.offseasonStep() != 0)
            throw new IllegalArgumentException("Offseason step " + save.offseasonStep() + " doesn't fit the " + phase().name().toLowerCase().replace('_', ' ') + " phase");
        offseasonStep = save.offseasonStep();
        if(save.upcomingCalendars() != null){
            if(phase() == Phase.IN_SEASON)
                throw new IllegalArgumentException("A season in progress can't have upcoming calendars");
            Map<Long, List<Long>> calendars = new LinkedHashMap<>();
            Map<Long, List<Integer>> weekends = new LinkedHashMap<>();
            Map<Long, java.util.Set<Integer>> guests = new LinkedHashMap<>();
            Map<Long, List<Integer>> seasonWeeks = new LinkedHashMap<>();
            Map<Long, Map<Integer, RaceFormat>> formats = new LinkedHashMap<>();
            for(WorldSave.CalendarSave c : save.upcomingCalendars()){
                if(c.formats() != null)
                    formats.put(c.seriesId(), formatsFrom(c.formats()));
                series(c.seriesId());
                c.trackIds().forEach(this::track);
                calendars.put(c.seriesId(), List.copyOf(c.trackIds()));
                if(c.weekends() != null)
                    weekends.put(c.seriesId(), c.weekends());
                if(c.openToGuests() != null)
                    guests.put(c.seriesId(), java.util.Set.copyOf(c.openToGuests()));
                if(c.weeks() != null)
                    seasonWeeks.put(c.seriesId(), c.weeks());
            }
            upcomingCalendars = Collections.unmodifiableMap(calendars);
            Season draft = new Season(seasons.size(), upcomingYear(), upcomingCalendars, Map.of(), Map.of(), loadLengths(save.upcomingRaceLengths()), playoffFormats(calendars.keySet()), weekends, guests, seasonWeeks);
            draft.setFormats(formats);
            upcomingFormats = draft.getFormats();
            upcomingRaceLengths = draft.getRaceLengths();
            upcomingWeekends = draft.getWeekends();
            upcomingWeeks = draft.getWeeks();
            upcomingGuestRaces = draft.getGuestRaces();
        }
        if(save.newTeamPlan() != null){
            if(offseasonStep != 4)
                throw new IllegalArgumentException("Only offseason step 4 can have a new-team plan");
            for(PlannedTeam planned : save.newTeamPlan()){
                if(planned == null || planned.kind() == null)
                    throw new IllegalArgumentException("Planned teams need a series and a kind");
                series(planned.seriesId());
            }
            newTeamPlan = new ArrayList<>(save.newTeamPlan());
        }
        if(save.carNumbers() != null)
            for(WorldSave.CarNumberSave n : save.carNumbers()){
                checkSavedId(n.id(), carNumbers.size(), "car number");
                driver(n.driverId());
                series(n.seriesId());
                for(CarNumber other : carNumbers.values())
                    if(other.getSeason() == n.season() && other.getSeriesId() == n.seriesId() && (other.getNumber() == n.number() || other.getDriverId() == n.driverId()))
                        throw new IllegalArgumentException("Car number " + n.number() + " clashes in series " + n.seriesId() + " for " + n.season());
                carNumbers.put(n.id(), new CarNumber(n.id(), n.season(), n.seriesId(), n.driverId(), n.number()));
            }
        if(save.raceNames() != null){   // null before 1.3
            java.util.Set<Integer> started = new HashSet<>();
            seasons.values().forEach(season -> started.add(season.getYear()));
            Map<Long, Map<Integer, String>> upcoming = new LinkedHashMap<>();
            for(WorldSave.RaceNameSave n : save.raceNames()){
                series(n.seriesId());
                if(n.name() == null || n.name().isBlank())
                    throw new IllegalArgumentException("A saved race name is blank");
                if(started.contains(n.season()))
                    raceNames.put(new RoundKey(n.season(), n.weekend(), n.seriesId()), n.name());
                else if(upcomingCalendars != null && n.season() == upcomingYear())
                    upcoming.computeIfAbsent(n.seriesId(), k -> new java.util.TreeMap<>()).put(n.weekend(), n.name());
                else
                    throw new IllegalArgumentException("Race name for " + n.season() + " belongs to no season");
            }
            upcomingRaceNames = Collections.unmodifiableMap(upcoming);
        }
        if(save.guestEntries() != null)
            for(WorldSave.GuestEntrySave g : save.guestEntries()){
                checkSavedId(g.id(), guestEntries.size(), "guest entry");
                series(g.seriesId());
                team(g.teamId());
                driver(g.driverId());
                guestEntries.put(g.id(), new GuestEntry(g.id(), g.season(), g.round(), g.seriesId(), g.teamId(), g.driverId()));
            }
        drivers.values().forEach(this::refreshStatus);
    }

    private static void checkSavedId(long id, int expected, String kind){
        if(id != expected)
            throw new IllegalArgumentException("Saved " + kind + " IDs must run from 0 without gaps (found " + id + " where " + expected + " belongs)");
    }

    private static RaceEntry entryFrom(WorldSave.RaceEntrySave e){
        return new RaceEntry(e.driverId(), e.teamId(), e.driverRating(), e.driverTrackAdjustment(), e.teamRating(), e.teamTrackAdjustment(),
            e.qualifyingRoll(), e.qualifyingScore(),
            e.gridPosition() == null ? OptionalInt.empty() : OptionalInt.of(e.gridPosition()),
            e.raceRoll() == null ? OptionalInt.empty() : OptionalInt.of(e.raceRoll()),
            e.gridBonusPercent() == null ? OptionalDouble.empty() : OptionalDouble.of(e.gridBonusPercent()),
            e.raceScore() == null ? OptionalDouble.empty() : OptionalDouble.of(e.raceScore()),
            e.lapsCompleted() == null ? OptionalInt.empty() : OptionalInt.of(e.lapsCompleted()),
            e.raceTimeMillis() == null ? OptionalLong.empty() : OptionalLong.of(e.raceTimeMillis()),
            e.status(),
            e.position() == null ? OptionalInt.empty() : OptionalInt.of(e.position()),
            e.points(), e.pole(), e.fastestLap(),
            e.stageRolls() == null ? List.of() : e.stageRolls(), e.stagePositions() == null ? List.of() : e.stagePositions(), e.stagePoints(), e.car(), stintsFrom(e.stints()), e.restartRolls() == null ? List.of() : e.restartRolls(),
            e.lapsLed() == null ? OptionalInt.empty() : OptionalInt.of(e.lapsLed()));
    }

    private static List<Stint> stintsFrom(List<Integer> values){
        if(values == null)
            return List.of();
        if(values.size() % 4 != 0)
            throw new IllegalArgumentException("Saved stints need four values each");
        List<Stint> stints = new ArrayList<>();
        for(int i = 0; i < values.size(); i += 4)
            stints.add(new Stint(values.get(i), values.get(i + 1), values.get(i + 2), values.get(i + 3)));
        return stints;
    }

    // ---------------------------------------------------------------- lookups

    public Rules getRules(){
        return rules;
    }
    public int getFirstYear(){
        return firstYear;
    }

    public Pyramid pyramid(long id){
        return find(pyramids, id, "pyramid");
    }
    public ScoringSystem scoringSystem(long id){
        return find(scoringSystems, id, "scoring system");
    }
    public Series series(long id){
        return find(series, id, "series");
    }
    public Track track(long id){
        return find(tracks, id, "track");
    }
    public Organization organization(long id){
        return find(organizations, id, "organization");
    }
    public Team team(long id){
        return find(teams, id, "team");
    }
    public Driver driver(long id){
        return find(drivers, id, "driver");
    }
    public SeatContract seatContract(long id){
        return find(seatContracts, id, "seat contract");
    }
    public AcademyContract academyContract(long id){
        return find(academyContracts, id, "academy contract");
    }
    public Absence absence(long id){
        return find(absences, id, "absence");
    }
    public Lineup lineup(long id){
        return find(lineups, id, "lineup");
    }
    public RaceResult raceResult(long id){
        return find(raceResults, id, "race result");
    }
    public Season season(int year){
        long id = (long) year - firstYear;
        if(!seasons.containsKey(id))
            throw new IllegalArgumentException("No season in " + year);
        return seasons.get(id);
    }

    private static <T> T find(Map<Long, T> map, long id, String kind){
        T value = map.get(id);
        if(value == null)
            throw new IllegalArgumentException("No " + kind + " with ID " + id);
        return value;
    }

    private Driver activeDriver(long id){
        Driver driver = driver(id);
        if(driver.getStatus() == DriverStatus.RETIRED)
            throw new IllegalArgumentException("Driver " + id + " has retired");
        return driver;
    }

    private Team activeTeam(long id){
        Team team = team(id);
        if(team.getStatus() == TeamStatus.FOLDED)
            throw new IllegalArgumentException("Team " + id + " has folded");
        return team;
    }

    public Collection<Pyramid> pyramids(){
        return Collections.unmodifiableCollection(pyramids.values());
    }
    public Collection<ScoringSystem> scoringSystems(){
        return Collections.unmodifiableCollection(scoringSystems.values());
    }
    public Collection<Series> allSeries(){
        return Collections.unmodifiableCollection(series.values());
    }
    public Collection<Track> tracks(){
        return Collections.unmodifiableCollection(tracks.values());
    }
    public Collection<Organization> organizations(){
        return Collections.unmodifiableCollection(organizations.values());
    }
    public Collection<Team> teams(){
        return Collections.unmodifiableCollection(teams.values());
    }
    public Collection<Driver> drivers(){
        return Collections.unmodifiableCollection(drivers.values());
    }
    public Collection<SeatContract> seatContracts(){
        return Collections.unmodifiableCollection(seatContracts.values());
    }
    public Collection<AcademyContract> academyContracts(){
        return Collections.unmodifiableCollection(academyContracts.values());
    }
    public Collection<Absence> absences(){
        return Collections.unmodifiableCollection(absences.values());
    }
    public Collection<Lineup> lineups(){
        return Collections.unmodifiableCollection(lineups.values());
    }
    public Collection<RaceResult> raceResults(){
        return Collections.unmodifiableCollection(raceResults.values());
    }
    public Collection<Season> seasons(){
        return Collections.unmodifiableCollection(seasons.values());
    }

    // A pyramid's series, top tier first
    public List<Series> seriesIn(long pyramidId){
        pyramid(pyramidId);
        return series.values().stream().filter(s -> s.getPyramidId() == pyramidId)
            .sorted(Comparator.comparingInt(Series::getTier).thenComparingLong(Series::getId)).toList();
    }

    public List<Team> activeTeamsIn(long seriesId){
        series(seriesId);
        return teams.values().stream().filter(t -> t.getSeriesId() == seriesId && t.getStatus() == TeamStatus.ACTIVE).toList();
    }

    // The organization's teams, folded ones included, but not those it sold
    public List<Team> teamsOf(long organizationId){
        organization(organizationId);
        return teams.values().stream().filter(t -> t.getOrganizationId() == organizationId).toList();
    }

    public List<Team> activeTeamsOf(long organizationId){
        return teamsOf(organizationId).stream().filter(t -> t.getStatus() == TeamStatus.ACTIVE).toList();
    }

    // Ends a contract just before (season, round), or before it starts if that's later
    private static void endBefore(SeatContract contract, int season, int round, ContractEndReason reason){
        if(point(season, round) <= point(contract.getStartSeason(), contract.getStartRound()))
            contract.terminate(contract.getStartSeason(), contract.getStartRound() - 1, reason);
        else
            contract.terminate(season, round - 1, reason);
    }

    // Saves from before 1.3 can hold a reserve deal with the very team the driver races for
    // (a reserve promoted mid-season kept the deal, and could be re-signed as reserve); each
    // such deal ends when the race seat starts. Seasons already settled are left as they were.
    private void endSameTeamReserves(){
        for(SeatContract race : List.copyOf(seatContracts.values())){
            if(race.getType() != ContractType.RACE)
                continue;
            for(SeatContract reserve : contractsOfDriver(race.getDriverId()))
                if(reserve.getType() == ContractType.RESERVE && reserve.getTeamId() == race.getTeamId() && !reserve.isTerminated()
                        && overlaps(startOf(race), endOf(race), startOf(reserve), endOf(reserve)))
                    endBefore(reserve, race.getStartSeason(), race.getStartRound(), ContractEndReason.PROMOTED);
        }
    }

    private void store(SeatContract contract){
        seatContracts.put(contract.getId(), contract);
        contractsByDriver.computeIfAbsent(contract.getDriverId(), k -> new ArrayList<>()).add(contract);
        contractsByTeam.computeIfAbsent(contract.getTeamId(), k -> new ArrayList<>()).add(contract);
    }
    private void store(AcademyContract place){
        academyContracts.put(place.getId(), place);
        academyByDriver.computeIfAbsent(place.getDriverId(), k -> new ArrayList<>()).add(place);
        academyByOrganization.computeIfAbsent(place.getOrganizationId(), k -> new ArrayList<>()).add(place);
    }
    private void store(Absence absence){
        absences.put(absence.getId(), absence);
        absencesByDriver.computeIfAbsent(absence.getDriverId(), k -> new ArrayList<>()).add(absence);
    }

    public List<SeatContract> contractsOfDriver(long driverId){
        driver(driverId);
        return List.copyOf(contractsByDriver.getOrDefault(driverId, List.of()));
    }

    public List<SeatContract> contractsOfTeam(long teamId){
        team(teamId);
        return List.copyOf(contractsByTeam.getOrDefault(teamId, List.of()));
    }

    public Optional<SeatContract> raceContractOf(long driverId, int season, int round){
        return contractOf(driverId, ContractType.RACE, season, round);
    }

    public Optional<SeatContract> reserveContractOf(long driverId, int season, int round){
        return contractOf(driverId, ContractType.RESERVE, season, round);
    }

    private Optional<SeatContract> contractOf(long driverId, ContractType type, int season, int round){
        driver(driverId);
        for(SeatContract c : contractsByDriver.getOrDefault(driverId, List.of()))
            if(c.getType() == type && c.isActiveIn(season, round))
                return Optional.of(c);
        return Optional.empty();
    }

    // Race drivers of a team in one round, in contract order
    public List<Long> raceDriversOf(long teamId, int season, int round){
        return contractsOfTeam(teamId).stream().filter(c -> c.getType() == ContractType.RACE && c.isActiveIn(season, round)).map(SeatContract::getDriverId).toList();
    }

    public List<Long> reservesOf(long teamId, int season, int round){
        return contractsOfTeam(teamId).stream().filter(c -> c.getType() == ContractType.RESERVE && c.isActiveIn(season, round)).map(SeatContract::getDriverId).toList();
    }

    public Optional<AcademyContract> academyOf(long driverId, int season){
        driver(driverId);
        for(AcademyContract a : academyByDriver.getOrDefault(driverId, List.of()))
            if(a.isActiveIn(season))
                return Optional.of(a);
        return Optional.empty();
    }

    public List<Long> academyMembers(long organizationId, int season){
        organization(organizationId);
        return academyByOrganization.getOrDefault(organizationId, List.of()).stream().filter(a -> a.isActiveIn(season)).map(AcademyContract::getDriverId).toList();
    }

    public Optional<Absence> absenceCovering(long driverId, int season, int round){
        driver(driverId);
        for(Absence a : absencesByDriver.getOrDefault(driverId, List.of()))
            if(a.covers(season, round))
                return Optional.of(a);
        return Optional.empty();
    }

    public Optional<Lineup> lineupOf(long teamId, int season, int round){
        team(teamId);
        return Optional.ofNullable(lineupByTeam.get(new RoundKey(season, round, teamId)));
    }

    // The lineup a driver is in for a round, if any
    public Optional<Lineup> lineupOfDriver(long driverId, int season, int round){
        driver(driverId);
        return Optional.ofNullable(lineupByDriver.get(new RoundKey(season, round, driverId)));
    }

    // A series' results for one season, in round order
    public List<RaceResult> resultsFor(int season, long seriesId){
        series(seriesId);
        return raceResults.values().stream().filter(r -> r.getSeason() == season && r.getSeriesId() == seriesId)
            .sorted(Comparator.comparingInt(RaceResult::getRound)).toList();
    }

    public Optional<RaceResult> resultOf(long seriesId, int season, int round){
        series(seriesId);
        return Optional.ofNullable(resultBySeries.get(new RoundKey(season, round, seriesId)));
    }
}
