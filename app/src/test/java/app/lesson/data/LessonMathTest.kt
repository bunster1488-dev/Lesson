package app.lesson.data

import org.junit.Assert.*
import org.junit.Test

class LessonMathTest {
    @Test fun weightedGradesNormaliseDifferentScales(){
        val grades=listOf(GradeEntity(subjectId=1,value=4.0,maxValue=5.0,weight=1.0,dateEpochDay=0),GradeEntity(subjectId=1,value=9.0,maxValue=10.0,weight=3.0,dateEpochDay=0))
        assertEquals(87.5,LessonMath.weightedPercentage(grades)!!,0.00001)
        assertNull(LessonMath.weightedPercentage(emptyList()))
    }
    @Test fun timetableTreatsEndAsExclusive(){
        val first=LessonEntity(id=1,subjectId=1,dayOfWeek=1,startMinute=480,durationMinutes=45)
        val second=first.copy(id=2,startMinute=525)
        assertEquals(first,LessonMath.activeLesson(listOf(first,second),1,480))
        assertEquals(second,LessonMath.activeLesson(listOf(first,second),1,525))
        assertNull(LessonMath.activeLesson(listOf(first),1,525))
        assertEquals(second,LessonMath.nextLesson(listOf(first,second),1,500))
        assertNull(LessonMath.activeLesson(listOf(first),7,500))
    }
    @Test fun invalidGradesAreRejected(){
        listOf(Double.NaN,Double.POSITIVE_INFINITY,-1.0,11.0).forEach{value->assertThrows(IllegalArgumentException::class.java){GradeEntity(subjectId=1,value=value,maxValue=10.0,dateEpochDay=0)}}
    }
    @Test fun lessonsCannotSpillIntoAnotherDay(){
        assertThrows(IllegalArgumentException::class.java){LessonEntity(subjectId=1,dayOfWeek=1,startMinute=1430,durationMinutes=30)}
    }
}
