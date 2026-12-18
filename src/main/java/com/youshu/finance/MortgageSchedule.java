package com.youshu.finance;

import java.time.LocalDate;

final class MortgageSchedule {
    static int remaining(LocalDate start, int total, LocalDate today) {
        int paid=0;
        while(paid<total && start.plusMonths(paid).isBefore(today)) paid++;
        return total-paid;
    }
}
