package com.fsd.dispatch.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fsd.dispatch.entity.ParkingSlotEntity;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface ParkingSlotMapper extends BaseMapper<ParkingSlotEntity> {

    List<ParkingSlotEntity> selectOrphanEnergySlots();

    int releaseOrphanEnergySlot(@Param("slotId") Long slotId, @Param("vehicleId") Long vehicleId);
}
