package com.fsd.admin.dto;

import com.fsd.dispatch.dto.DispatchExceptionResolveRequest;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/** 每条异常独立提交并返回处置结果。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AdminDispatchExceptionBatchResolveRequest extends AdminDispatchExceptionResolveRequest {

    @NotEmpty(message = "exceptionIds must not be empty")
    private List<@jakarta.validation.constraints.NotNull Long> exceptionIds;

    @Override
    public DispatchExceptionResolveRequest toDispatchRequest() {
        return super.toDispatchRequest();
    }
}
