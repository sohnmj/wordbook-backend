package wordbook.backend.error.api;

import wordbook.backend.error.CustomException;
import wordbook.backend.error.ErrorCode;

public class WordRejectedException extends CustomException {

    public WordRejectedException(ErrorCode errorCode){
        super(errorCode);
    }
}
