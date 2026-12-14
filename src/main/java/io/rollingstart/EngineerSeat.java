package io.rollingstart;

// 2.0: the team an engineer worked for in a season and the driver whose car they ran (null: none was known)
public record EngineerSeat(int season, long engineerId, long teamId, Long driverId) {}
