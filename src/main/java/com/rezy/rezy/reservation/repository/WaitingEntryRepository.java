package com.rezy.rezy.reservation.repository;

import com.rezy.rezy.reservation.domain.WaitingEntry;
import com.rezy.rezy.reservation.domain.WaitingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface WaitingEntryRepository extends JpaRepository<WaitingEntry, String> {

    @Query("select count(w) from WaitingEntry w " +
            "where w.capacity.slotCapacityId = :capacityId and w.status = :status")
    long countByCapacityAndStatus(@Param("capacityId") String capacityId,
                                  @Param("status") WaitingStatus status);

    // 같은 버킷 줄에 이미 서 있는지 (번호표 중복 방지)
    @Query("select count(w) > 0 from WaitingEntry w " +
            "where w.user.userId = :userId and w.capacity.slotCapacityId = :capacityId " +
            "and w.status in :statuses")
    boolean existsInLine(@Param("userId") String userId,
                         @Param("capacityId") String capacityId,
                         @Param("statuses") List<WaitingStatus> statuses);

    // 줄 맨 앞 - 버킷 행 락을 쥔 뒤에 부른다
    // FOR UPDATE 인 이유 : 일반 SELECT 는 트랜잭션 스냅샷을 읽어서,
    // 버킷 락을 기다리는 사이 다른 취소가 승급시킨 1번을 여전히 WAITING 으로 본다
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WaitingEntry w " +
            "where w.capacity.slotCapacityId = :capacityId and w.status = :status " +
            "order by w.createdAt asc, w.waitingId asc")
    List<WaitingEntry> findLineForUpdate(@Param("capacityId") String capacityId,
                                         @Param("status") WaitingStatus status,
                                         Pageable pageable);

    @Query("select w.capacity.slotCapacityId from WaitingEntry w where w.waitingId = :id")
    Optional<String> findCapacityIdById(@Param("id") String id);

    // 확정 - 아직 OFFERED 이고 시간 안일 때만. 0건이면 이미 만료됐거나 다음으로 넘어간 것
    @Modifying
    @Query("update WaitingEntry w set w.status = com.rezy.rezy.reservation.domain.WaitingStatus.CONFIRMED, " +
            "w.activeCapacityId = null " +
            "where w.waitingId = :id " +
            "and w.status = com.rezy.rezy.reservation.domain.WaitingStatus.OFFERED " +
            "and w.offerExpiresAt > :now")
    int confirmOffer(@Param("id") String id, @Param("now") LocalDateTime now);

    // 줄서기 취소(대기 중) - WAITING 일 때만. 버킷 락을 쥔 뒤 상태를 다시 확인해 원자적으로 끝냄
    // 잠그는 사이 OFFERED 로 승급됐으면 0건 → OFFERED 취소는 cancelOffer 가 맡는다
    @Modifying
    @Query("update WaitingEntry w set w.status = com.rezy.rezy.reservation.domain.WaitingStatus.CANCELLED, " +
            "w.activeCapacityId = null " +
            "where w.waitingId = :id " +
            "and w.status = com.rezy.rezy.reservation.domain.WaitingStatus.WAITING")
    int cancelWaiting(@Param("id") String id);

    // 줄서기 취소(자리 받은 뒤) - OFFERED 일 때만. 넘겨받은 자리를 포기하는 것이므로
    // 호출 측이 이어서 handOver 로 다음 대기자에게 넘기거나 공용 재고로 돌려야 한다
    @Modifying
    @Query("update WaitingEntry w set w.status = com.rezy.rezy.reservation.domain.WaitingStatus.CANCELLED, " +
            "w.activeCapacityId = null " +
            "where w.waitingId = :id " +
            "and w.status = com.rezy.rezy.reservation.domain.WaitingStatus.OFFERED")
    int cancelOffer(@Param("id") String id);

    // 만료 - 확정과 조건이 겹치지 않으므로 둘 중 하나만 1건이 된다
    @Modifying
    @Query("update WaitingEntry w set w.status = com.rezy.rezy.reservation.domain.WaitingStatus.EXPIRED, " +
            "w.activeCapacityId = null " +
            "where w.waitingId = :id " +
            "and w.status = com.rezy.rezy.reservation.domain.WaitingStatus.OFFERED " +
            "and w.offerExpiresAt <= :now")
    int expireOffer(@Param("id") String id, @Param("now") LocalDateTime now);

    // 마감 시각이 지난 슬롯의 WAITING 을 일괄 만료
    @Modifying
    @Query("update WaitingEntry w set w.status = com.rezy.rezy.reservation.domain.WaitingStatus.EXPIRED, " +
            "w.activeCapacityId = null " +
            "where w.status = com.rezy.rezy.reservation.domain.WaitingStatus.WAITING " +
            "and w.capacity.slotCapacityId in (select sc.slotCapacityId from SlotCapacity sc " +
            "where sc.slot.slotDatetime < :closedBefore)")
    int expireWaitingOfSlotsBefore(@Param("closedBefore") LocalDateTime closedBefore);

    @Query("select w.waitingId from WaitingEntry w " +
            "where w.status = com.rezy.rezy.reservation.domain.WaitingStatus.OFFERED " +
            "and w.offerExpiresAt <= :now")
    List<String> findExpiredOfferIds(@Param("now") LocalDateTime now);

    // 내가 대기하는 중인 가게들 목록 - 가게/시간/인원까지 한 번에
    // 여러 가게 예약하고잇을수도 잇으니까..
    @Query("select w from WaitingEntry w " +
            "join fetch w.capacity c join fetch c.slot s join fetch s.store " +
            "where w.user.userId = :userId and w.status in :statuses " +
            "order by w.createdAt asc, w.waitingId asc")
    List<WaitingEntry> findActiveByUser(@Param("userId") String userId,
                                        @Param("statuses") List<WaitingStatus> statuses);

    // 줄 서기 전 미리보기용 - 지금 이 줄에 활성으로 서 있는 인원(WAITING + OFFERED)
    // 여기에 +1 이 "서면 받을 번호". 새로 서는 사람은 맨 뒤라 countAhead 와 같은 값이 된다
    @Query("select count(w) from WaitingEntry w " +
            "where w.capacity.slotCapacityId = :capacityId " +
            "and w.status in (com.rezy.rezy.reservation.domain.WaitingStatus.WAITING, " +
            "com.rezy.rezy.reservation.domain.WaitingStatus.OFFERED)")
    long countActive(@Param("capacityId") String capacityId);

    // 내 앞에 몇 명인지 - 자리를 넘겨받은(OFFERED) 사람 전부 + 나보다 먼저 줄 선 WAITING
    @Query("select count(w) from WaitingEntry w " +
            "where w.capacity.slotCapacityId = :capacityId and (" +
            "w.status = com.rezy.rezy.reservation.domain.WaitingStatus.OFFERED " +
            "or (w.status = com.rezy.rezy.reservation.domain.WaitingStatus.WAITING " +
            "and (w.createdAt < :createdAt or (w.createdAt = :createdAt and w.waitingId < :waitingId))))")
    long countAhead(@Param("capacityId") String capacityId,
                    @Param("createdAt") LocalDateTime createdAt,
                    @Param("waitingId") String waitingId);
}
